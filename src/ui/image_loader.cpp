#include "ui/image_loader.hpp"

#include <cstdio>
#include <webp/decode.h>
#include <cstdlib>

extern "C" {
unsigned char *stbi_load_from_memory(const unsigned char *buffer, int len, int *x, int *y, int *comp, int req_comp);
void stbi_image_free(void *retval_from_stbi_load);
}

namespace ml::ui {

bool decodeImage(const std::string &bytes, int w, int h, Image &out)
{
    if (bytes.empty() || w <= 0 || h <= 0 || bytes.size() > 0x7FFFFFFF) return false;
    int sw = 0, sh = 0, comp = 0;
    const bool webp = bytes.size() > 12 && bytes.compare(0, 4, "RIFF") == 0 && bytes.compare(8, 4, "WEBP") == 0;
    const auto *raw = reinterpret_cast<const unsigned char *>(bytes.data());
    if (webp && (!WebPGetInfo(raw, bytes.size(), &sw, &sh) || int64_t(sw) * sh > 40LL * 1000 * 1000)) return false;
    unsigned char *px = webp ? WebPDecodeRGB(raw, bytes.size(), &sw, &sh)
                             : stbi_load_from_memory(raw, int(bytes.size()), &sw, &sh, &comp, 3);
    auto release = [webp](unsigned char *p) { if (webp) WebPFree(p); else stbi_image_free(p); };
    if (!px) return false;
    if (sw <= 0 || sh <= 0 || int64_t(sw) * sh > 40LL * 1000 * 1000) { release(px); return false; }
    // cover crop: scale so the image fills w x h, centred
    double scale = std::max(double(w) / sw, double(h) / sh);
    double cropW = w / scale, cropH = h / scale;
    double ox = (sw - cropW) / 2, oy = (sh - cropH) / 2;
    out.w = w;
    out.h = h;
    out.px.assign(size_t(w) * h, 0xFF000000u);
    // box filter over the source area of each destination pixel (good for downscaling posters)
    for (int y = 0; y < h; y++) {
        int y0 = int(oy + y / scale), y1 = std::max(y0 + 1, int(oy + (y + 1) / scale));
        y1 = std::min(y1, sh);
        for (int x = 0; x < w; x++) {
            int x0 = int(ox + x / scale), x1 = std::max(x0 + 1, int(ox + (x + 1) / scale));
            x1 = std::min(x1, sw);
            unsigned r = 0, g = 0, b = 0, n = 0;
            for (int sy = y0; sy < y1; sy += 1 + (y1 - y0) / 4)
                for (int sx = x0; sx < x1; sx += 1 + (x1 - x0) / 4) {
                    const unsigned char *p = px + (size_t(sy) * sw + sx) * 3;
                    r += p[0]; g += p[1]; b += p[2]; n++;
                }
            if (n) out.px[size_t(y) * w + x] = 0xFF000000u | (r / n) << 16 | (g / n) << 8 | (b / n);
        }
    }
    release(px);
    return true;
}

void ImageLoader::start()
{
    if (started_.exchange(true) || !http_) return;
    const int n = platform_.desktop() ? 4 : 2;   // one slow server must not hold every cover
    for (int i = 0; i < n; i++) {
        running_++;
        if (!platform_.startThread(&ImageLoader::threadMain, this, "ml_images")) running_--;
    }
    if (running_.load() == 0) started_ = false;
}

ImageLoader::~ImageLoader()
{
    quit_ = true;
    // a download in progress can take up to its timeout (10 s)
    for (int i = 0; i < 1100 && running_.load() > 0; i++) platform_.sleepMs(10);
}

const Image *ImageLoader::get(const std::string &url, int w, int h)
{
    if (url.empty() || !http_) return nullptr;
    std::string key = url + "#" + std::to_string(w) + "x" + std::to_string(h);
    lock();
    auto it = done_.find(key);
    const Image *res = nullptr;
    if (it != done_.end()) { it->second.used = tick_; res = &it->second.img; }
    if (!res && !failed_.count(key) && !queued_.count(key)) {
        Url u = parseUrl(url);
        bool ok = u.valid && (u.scheme == "http" || http_->supportsHttps());
        if (ok) {
            queued_[key] = true;
            queue_.push_back({key, url, w, h});
            if (queue_.size() > 48) { queued_.erase(queue_.front().key); queue_.pop_front(); }   // keep recent requests
        } else {
            failed_[key] = true;
        }
    }
    unlock();
    return res;   // valid until the next trim() (called by the UI thread between frames)
}

void ImageLoader::trim()
{
    lock();
    tick_++;
    while (done_.size() > kMaxImages) {   // the ones not seen for the longest time go first
        auto old = done_.begin();
        for (auto it = done_.begin(); it != done_.end(); ++it) if (it->second.used < old->second.used) old = it;
        if (old->second.used + 1 >= tick_) break;   // still on screen
        done_.erase(old);
    }
    unlock();
}

void ImageLoader::threadMain(void *self) { static_cast<ImageLoader *>(self)->run(); }

void ImageLoader::run()
{
    while (!quit_.load()) {
        Job job;
        bool have = false;
        lock();
        if (!queue_.empty()) { job = queue_.back(); queue_.pop_back(); have = true; }   // newest first (on screen)
        unlock();
        if (!have) { platform_.sleepMs(30); continue; }
        HttpRequest req;
        req.url = job.url;
        req.timeoutMs = 10000;
        req.maxBytes = kMaxBytes;
        HttpResponse r = http_->get(req);
        Image img;
        bool ok = r.ok() && decodeImage(r.body, job.w, job.h, img);
        if (!ok) std::fprintf(stderr, "[capa] %s: HTTP %d %s, %s, %zu bytes\n", parseUrl(job.url).host.c_str(), r.status, r.error.c_str(), r.contentType.c_str(), r.body.size());
        lock();
        queued_.erase(job.key);
        if (ok) {
            // Only inserts here (unordered_map keeps element addresses stable); trimming happens on the
            // UI thread in trim(), between frames, so a pointer from get() is valid for the whole frame.
            done_[job.key] = Kept{std::move(img), tick_};
        } else {
            failed_[job.key] = true;
        }
        unlock();
        if (ok) updated_ = true;
    }
    running_--;
}

}  // namespace ml::ui
