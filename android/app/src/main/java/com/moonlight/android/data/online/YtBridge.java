package com.moonlight.android.data.online;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonWriter;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.playlist.PlaylistInfo;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.services.youtube.InnertubeClientRequestInfo;
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.utils.JsonUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.RequestBody;

/**
 * Ponte para o NewPipeExtractor (GPL-3.0), que fala com o InnerTube — a API
 * interna do YouTube Music, a mesma ideia usada por RiMusic e Mochy Music.
 *
 * É Java de propósito: a biblioteca é compilada com um Kotlin mais novo que o
 * do projeto, e o javac lê as classes dela sem depender do metadata Kotlin.
 * Todas as funções aqui bloqueiam: chamar fora da thread principal.
 */
public final class YtBridge {
    private YtBridge() { }

    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

    public static final class Track {
        public final String id, title, artist, thumb;
        public final long durationSec;

        Track(final String id, final String title, final String artist, final String thumb, final long durationSec) {
            this.id = id;
            this.title = title;
            this.artist = artist;
            this.thumb = thumb;
            this.durationSec = durationSec;
        }
    }

    public static final class PlaylistData {
        public final String name;
        public final List<Track> tracks;

        public boolean complete = true;

        PlaylistData(final String name, final List<Track> tracks) {
            this.name = name;
            this.tracks = tracks;
        }
    }

    public static final class Audio {
        public final String url, userAgent;
        public final boolean web;

        Audio(final String url, final String userAgent, final boolean web) {
            this.url = url;
            this.userAgent = userAgent;
            this.web = web;
        }
    }

    private static boolean ready = false;

    private static synchronized StreamingService service() {
        if (!ready) {
            NewPipe.init(new OkDownloader(), new Localization("pt", "BR"), new ContentCountry("BR"));
            ready = true;
        }
        return ServiceList.YouTube;
    }

    /** Busca faixas no YouTube Music (filtro "Músicas"). */
    public static List<Track> searchSongs(final String query) throws Exception {
        final StreamingService yt = service();
        final SearchInfo info = SearchInfo.getInfo(yt, yt.getSearchQHFactory().fromQuery(
                query, Collections.singletonList(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), ""));
        final List<Track> out = new ArrayList<>();
        for (final InfoItem item : info.getRelatedItems()) {
            addTrack(yt, item, out);
        }
        return out;
    }

    /** Lê uma playlist pública ou não listada pelo link. */
    public static PlaylistData playlist(final String url) throws Exception {
        final StreamingService yt = service();
        final PlaylistInfo info = PlaylistInfo.getInfo(yt, url);
        final List<Track> out = new ArrayList<>();
        for (final InfoItem item : info.getRelatedItems()) {
            addTrack(yt, item, out);
        }
        Page next = info.getNextPage();
        for (int i = 0; i < 30 && Page.isValid(next); i++) {
            final ListExtractor.InfoItemsPage<StreamInfoItem> page = PlaylistInfo.getMoreItems(yt, url, next);
            for (final InfoItem item : page.getItems()) {
                addTrack(yt, item, out);
            }
            next = page.getNextPage();
        }
        final PlaylistData data = new PlaylistData(info.getName(), out);
        data.complete = !Page.isValid(next);
        return data;
    }

    /** Melhor áudio direto (sem vídeo) para um ID do YouTube. */
    private static final Localization LANG = new Localization("pt", "BR");
    private static final ContentCountry COUNTRY = new ContentCountry("BR");
    private static final long VISITOR_TTL_MS = 60 * 60 * 1000L;
    private static String visitor;
    private static long visitorAt;

    private static Map<String, List<String>> visionHeaders() {
        return Map.of("User-Agent", Collections.singletonList(YoutubeParsingHelper.getVisionOsUserAgent(LANG)),
                "X-Goog-Api-Format-Version", Collections.singletonList("2"));
    }

    private static synchronized String visitor() throws Exception {
        if (visitor == null || System.currentTimeMillis() - visitorAt > VISITOR_TTL_MS) {
            visitor = YoutubeParsingHelper.getVisitorDataFromInnertube(InnertubeClientRequestInfo.ofVisionOsClient(),
                    LANG, COUNTRY, visionHeaders(), YoutubeParsingHelper.YOUTUBEI_V1_URL, null, false);
            visitorAt = System.currentTimeMillis();
        }
        return visitor;
    }

    /** Sessão anônima nova. A antiga foi recusada: pedir outro link com ela dá na mesma. */
    public static synchronized void newSession() {
        visitor = null;
    }

    private static final OkHttpClient PROBE = new OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS).build();
    private static final java.util.regex.Pattern LENGTH = java.util.regex.Pattern.compile("[?&]clen=(\\d+)");

    /**
     * O YouTube às vezes entrega o começo da música e recusa (403) o resto. Pede dois
     * bytes lá do fim: se vierem, o link serve para a faixa inteira.
     */
    public static boolean wholeFile(final Audio a) {
        final java.util.regex.Matcher m = LENGTH.matcher(a.url);
        final long at = m.find() ? Long.parseLong(m.group(1)) * 9 / 10 : 1_500_000L;
        final okhttp3.Request.Builder b = new okhttp3.Request.Builder().url(a.url).post(RequestBody.create(new byte[]{0x78, 0}))
                .header("User-Agent", a.userAgent).header("Range", "bytes=" + at + "-" + (at + 1));
        if (a.web) {
            b.header("Origin", "https://www.youtube.com").header("Referer", "https://www.youtube.com");
        }
        try (okhttp3.Response r = PROBE.newCall(b.build()).execute()) {
            return r.code() != 403;
        } catch (final IOException e) {
            return true;      // internet falhando não é recusa: quem decide é o player
        }
    }

    /** Deixa a conexão aberta e a sessão pronta antes do primeiro toque. */
    public static void warmUp() throws Exception {
        service();
        visitor();
    }

    /**
     * Link do áudio. O caminho completo da biblioteca faz de cinco a sete
     * pedidos em fila (capas, descrição, comentários, recomendações...) e só um
     * deles serve para tocar. Aqui vai só esse; se falhar, usa o completo.
     */
    public static Audio audio(final String videoId) throws Exception {
        service();
        try {
            return quickAudio(videoId);
        } catch (final Exception e) {
            android.util.Log.i("OnlineMusic", "caminho curto falhou, usando o completo: " + e);
            synchronized (YtBridge.class) {
                visitor = null;
            }
            return fullAudio(videoId);
        }
    }

    private static Audio quickAudio(final String videoId) throws Exception {
        final InnertubeClientRequestInfo client = InnertubeClientRequestInfo.ofVisionOsClient();
        client.clientInfo.visitorData = visitor();
        final String cpn = YoutubeParsingHelper.generateContentPlaybackNonce();
        final byte[] body = JsonWriter.string(YoutubeParsingHelper.prepareJsonBuilder(LANG, COUNTRY, client, null)
                .value("videoId", videoId).value("cpn", cpn)
                .value("contentCheckOk", true).value("racyCheckOk", true)
                .done()).getBytes(StandardCharsets.UTF_8);
        final JsonObject r = JsonUtils.toJsonObject(YoutubeParsingHelper.getValidJsonResponseBody(
                NewPipe.getDownloader().postWithContentTypeJson(YoutubeParsingHelper.YOUTUBEI_V1_GAPIS_URL + "player?"
                        + YoutubeParsingHelper.DISABLE_PRETTY_PRINT_PARAMETER + "&t=" + YoutubeParsingHelper.generateTParameter()
                        + "&id=" + videoId, visionHeaders(), body, LANG)));
        if (!"OK".equalsIgnoreCase(r.getObject("playabilityStatus").getString("status"))
                || !videoId.equals(r.getObject("videoDetails").getString("videoId"))) {
            throw new IOException(r.getObject("playabilityStatus").getString("status") + ": "
                    + r.getObject("playabilityStatus").getString("reason"));
        }
        String url = null;
        int best = -1;
        final JsonArray formats = r.getObject("streamingData").getArray("adaptiveFormats");
        for (int i = 0; i < formats.size(); i++) {
            final JsonObject f = formats.getObject(i);
            // Faixas dubladas por IA ficam de fora: só a original.
            final boolean dubbed = f.has("audioTrack") && !f.getObject("audioTrack").getBoolean("audioIsDefault", true);
            if (f.getString("mimeType", "").startsWith("audio/") && f.has("url") && !dubbed && f.getInt("bitrate", 0) > best) {
                best = f.getInt("bitrate", 0);
                url = f.getString("url");
            }
        }
        if (url == null) {
            throw new IOException("resposta sem link de áudio");
        }
        url = YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, url) + "&cpn=" + cpn;
        return new Audio(url, YoutubeParsingHelper.getVisionOsUserAgent(null), false);
    }

    /** Segunda opinião: o caminho completo do extrator, para quando o curto vem recusado. */
    public static Audio audioAgain(final String videoId) throws Exception {
        service();
        return fullAudio(videoId);
    }

    private static Audio fullAudio(final String videoId) throws Exception {
        final StreamingService yt = service();
        final StreamInfo info = StreamInfo.getInfo(yt, "https://www.youtube.com/watch?v=" + videoId);
        AudioStream best = null;
        for (final AudioStream s : info.getAudioStreams()) {
            if (!s.isUrl() || s.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) {
                continue;
            }
            if (best == null || s.getAverageBitrate() > best.getAverageBitrate()) {
                best = s;
            }
        }
        if (best == null) {
            throw new IOException("O YouTube não liberou áudio para esta faixa");
        }
        final String url = best.getContent();
        final boolean vision = YoutubeParsingHelper.isVisionOsStreamingUrl(url);
        return new Audio(url, vision ? YoutubeParsingHelper.getVisionOsUserAgent(null) : DESKTOP_UA,
                YoutubeParsingHelper.isWebStreamingUrl(url));
    }

    /** Versão atual do cliente web do YouTube Music, exigida pelas chamadas de catálogo. */
    public static String musicClientVersion() {
        service();
        try {
            return YoutubeParsingHelper.getYoutubeMusicClientVersion();
        } catch (final Exception e) {
            return "1.20261201.01.00";
        }
    }

    private static void addTrack(final StreamingService yt, final InfoItem item, final List<Track> out) {
        if (!(item instanceof StreamInfoItem)) {
            return;
        }
        final StreamInfoItem s = (StreamInfoItem) item;
        final String id;
        try {
            id = yt.getStreamLHFactory().getId(s.getUrl());
        } catch (final Exception e) {
            return;
        }
        String thumb = "";
        int best = -2;
        for (final Image img : s.getThumbnails()) {
            if (img.getHeight() > best) {
                best = img.getHeight();
                thumb = img.getUrl();
            }
        }
        final String artist = s.getUploaderName() == null ? "" : s.getUploaderName().replace(" - Topic", "");
        out.add(new Track(id, s.getName(), artist, thumb.replaceAll("=w\\d+-h\\d+", "=w544-h544"), s.getDuration()));
    }

    private static final class OkDownloader extends Downloader {
        private final OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build();

        @Override
        public Response execute(final Request request) throws IOException, ReCaptchaException {
            final byte[] data = request.dataToSend();
            final String method = request.httpMethod();
            RequestBody body = null;
            if (data != null) {
                body = RequestBody.create(data);
            } else if ("POST".equals(method)) {
                body = RequestBody.create(new byte[0]);
            }
            final okhttp3.Request.Builder b = new okhttp3.Request.Builder()
                    .url(request.url())
                    .method(method, body)
                    .header("User-Agent", DESKTOP_UA);
            for (final Map.Entry<String, List<String>> h : request.headers().entrySet()) {
                b.removeHeader(h.getKey());
                for (final String v : h.getValue()) {
                    b.addHeader(h.getKey(), v);
                }
            }
            try (okhttp3.Response r = http.newCall(b.build()).execute()) {
                if (r.code() == 429) {
                    throw new ReCaptchaException("Muitas buscas seguidas", request.url());
                }
                final String text = r.body() == null ? "" : r.body().string();
                return new Response(r.code(), r.message(), r.headers().toMultimap(), text,
                        r.request().url().toString());
            }
        }
    }
}
