# Compatibilidade — o que foi verificado e onde

Legenda: **PC** = testado no computador (Linux, testes automáticos). **PS4** = testado no console.
Resultados do console estão na tabela "Testes no console".

| Componente | Compila PS4 | PC | PS4 | Observação |
|---|---|---|---|---|
| libc++ 18.1.8 (static, sem exceções/localização) | sim | — | não | Construída por `toolchain/build-libcxx.sh`. Um programa C++17 de teste (vector, string, map, function, unique_ptr, dynamic_cast) linka sem símbolos pendentes. |
| Startup C++ | sim | — | não | Binário sem `.init_array` e sem `__cxa_guard` (verificado com `nm`/`readelf`). |
| VideoOut 1920x1080 ARGB linear, 2 buffers | sim | — | não | Mesma sequência dos exemplos OpenOrbis. |
| Controle (scePad, usuário inicial) | sim | via script | não | Leitura por polling: o mesmo método funcionou no nosso plugin no console. |
| AudioOut 48 kHz S16 estéreo, 1024 quadros | sim | sim (sink) | não | Formato já validado no console pelo plugin de música. |
| Arquivos via libkernel + Getdents | sim | sim (POSIX) | não | Mesmo código-base que funcionou no DevHub. |
| GoldHEN `sys_sdk_jailbreak` (USB/`/data`) | sim (se `GOLDHEN_SDK`) | — | não | Chamado só depois de carregar as fontes de `/app0` (depois do jailbreak `/app0` fica inacessível — achado de testes anteriores). |
| Threads (`scePthreadCreate`) | sim | std::thread | não | |
| Rede HTTP/HTTPS própria (sockets libSceNet + Mbed TLS 3.6.4) | sim | sim (servidores locais HTTP e TLS 1.2/1.3, certificados de teste) | **sim (01.13: Testar internet → tudo certo)** | Substitui libSceHttp/libSceSsl, que no console recusaram todo HTTPS com `0x8095F00C`. Verificação de cadeia, datas e nome sempre ligada; 25 raízes Mozilla embutidas. Números de opções de socket e `sceRandomGetRandomNumber` tirados do shadPS4 (fatos de interface). |
| Controle pelo celular (servidor na rede local, PIN) | sim | sim (teste de ponta a ponta no PC) | não (01.09) | Porta 8080 (ou seguinte), desligado por padrão; 5 PINs errados bloqueiam por 60 s. |
| Atualização automática (`update.json` no branch `claude/updates`, ou GitHub Releases → `/data/pkg`; instalação pelo GoldHEN desde 01.11) | sim | busca, download e conferência sha256 testados no PC contra servidor local; feed publicado conferido com curl | não (01.10) | Instalação por `sceBgftServiceIntDownloadRegisterTaskByStorageEx`, fluxo do homebrew PS4-4PT (só fatos). Por cima da versão instalada exige remover antes (opção explícita); o PKG fica em `/data/pkg` para o GoldHEN Package Installer. |
| Vídeo pela internet via cliente próprio (callbacks de arquivo do AvPlayer + Range) | sim | leitura por Range testada no PC | não (01.09) | HLS (`.m3u8`) ainda vai pelo player do sistema. Formato continua limitado ao que o AvPlayer decodifica (MP4 H.264/AAC); MKV/HEVC provavelmente não. |
| Rádios (Radio Browser + MP3 ao vivo) | sim | sim | não | Só estações MP3 (minimp3); AAC/HLS ficam de fora. Streams de rádio aceitam `http://` (só áudio é decodificado); a API do diretório exige HTTPS. Servidores SHOUTcast antigos respondem `ICY 200`; no PC aceitamos, no PS4 depende do sceHttp. |
| Vídeo (libSceAvPlayer + NV12→ARGB por CPU) | sim | conversão NV12 testada (7,6 ms/quadro 1080p no PC) | não | Experimental. Declarações da ABI escritas a partir da documentação do emulador shadPS4 (só fatos de interface), tamanhos conferidos com `static_assert`. Memória de quadro em memória direta. O player mostra em que passo parou (△). |
| SDL2 | não usado | — | — | Não disponível no toolchain construído do código-fonte. |
| FreeType do sistema | não usado | — | — | stb_truetype no lugar. |

## Testes no console

| Versão | Resultado relatado |
|---|---|
| 01.02 | PKG instala e abre. A tela ficava presa na imagem de abertura (`pic1.png`); a interface só aparecia por um instante ao fechar o app. Causa provável: faltava `sceSystemServiceHideSplashScreen()`. Controle, áudio e rede: não deu para avaliar. |
| 01.03 | Correção acima + redesenho forçado nos primeiros quadros. **Testado no PS4: interface aparece e navega ("funciona tudo").** Filmes/séries mostram só a demonstração, como esperado. |
| 01.04 | Player de vídeo experimental (libSceAvPlayer). **Aguardando teste.** |
| 01.05 | Pôsteres reais das fontes, importar fontes por arquivo no pendrive. Relato: importar "não abriu" (arquivo provavelmente com outro nome/extensão dupla). |
| 01.06 | **Testado no PS4:** teclado do sistema (IME) abre normalmente; músicas de `/data/devhub/Music` aparecem. **Falha:** app indica "sem internet" com o console conectado; fontes não importam. |
| 01.07 | **Testado no PS4:** a internet inicia ("Internet do PS4 iniciada"), mas todo HTTPS falha no envio com `0x8095F00C` (example.com e as 4 fontes do usuário). Causa provável: lista de certificados raiz desatualizada no firmware (mesmo erro relatado por outro homebrew). |
| 01.08 | 25 raízes atuais adicionadas com `sceHttpsLoadCert`. **Testado no PS4:** "25 certificados" carregados, data do console correta, HTTP comum responde (~700 bytes), mas **todo HTTPS continua falhando com `0x8095F00C`** (example.com, fontes, rádios, filmes). Conclusão: o TLS do sistema nesse firmware não serve. |
| 01.09 | HTTP/TLS próprios (Mbed TLS sobre sockets do sistema), controle pelo celular, vídeo pela internet lido pelo cliente próprio. **Aguardando teste** (o usuário ainda estava no 01.08 ao relatar que o vídeo não abre). |
| 01.10 | Filmes/Séries em fileiras (uma por catálogo da fonte — muitas fontes nomeiam por serviço, ex. "Netflix" — e uma por gênero quando o catálogo oferece filtro), carregadas em segundo plano. Atualização pelo GitHub Releases (procura ao abrir, baixa para `/data/pkg`, instala via serviço BGFT — experimental). Endereços `http://` escolhidos pelo usuário são aceitos. **Testado no PS4: fechou logo ao abrir (CE-34878-0).** Causa mais provável: `sceRandomGetRandomNumber` (semente do Mbed TLS) chamado sem carregar o módulo `libSceRandom`, que o sistema não carrega sozinho — o mesmo valeria para o 01.09, nunca instalado. |
| 01.11 | Carrega `ORBIS_SYSMODULE_RANDOM` antes do primeiro uso; instalador automático (BGFT) retirado do binário; NetCtl só quando o controle pelo celular precisa; busca de atualização 6 s depois de abrir; **diagnóstico de abertura**: o app grava o passo arriscado em `startup.txt` e, se fechar, mostra na abertura seguinte onde parou e abre sem os recursos automáticos. **Testado no PS4: ficou preso na tela de abertura.** Causa: o Início buscava os catálogos das fontes de forma síncrona antes do primeiro quadro; com a rede própria funcionando (ou demorando até o tempo limite) a interface não aparecia. |
| 01.12 | Início carrega os catálogos das fontes em segundo plano; nenhuma rede antes do primeiro quadro; módulo Random só carregado no primeiro HTTPS; "Testar internet" roda numa thread. **Testado no PS4: abre normalmente.** HTTP comum responde; HTTPS do example.com: "emissor do certificado desconhecido" (o handshake TLS próprio funciona, falta a raiz). Busca de atualização: DNS `0x804101E1` (RESOLVER_ENODNS) logo depois de abrir. |
| 01.13 | 163 raízes (Mozilla atual + certifi 2024.8.30, sem vencidas); erro de emissor mostra onde a cadeia termina; DNS serializado com tempo limite e 3 tentativas; controle pelo celular com QR code (entra sem digitar o PIN). **Testado no PS4: "Testar internet" → tudo certo (HTTPS próprio funcionando).** Controle pelo celular: o celular não conectou em ~20 min (causa desconhecida). Série de uma fonte: tela travou ao abrir e o player respondeu `sceAvPlayerAddSource` 0x806A0002 (OPERATION_FAILED). |
| 01.14 | Player: abre depois de mostrar "Abrindo o vídeo...", identifica o formato (MKV/AVI/página HTML dão mensagem clara; MP4 recusado sugere codec HEVC); vídeo MP4 de teste conhecido (H.264/AAC) publicado junto das atualizações e oferecido depois de "Testar internet". QR: teste do servidor de dentro do PS4 e contador de conexões recebidas. **Testado no PS4: fechou (CE-34878-0) ao começar a assistir.** Atualização pelo app: "não foi" (detalhe pendente). |
| 01.15 | Leituras do vídeo pela rede (incluindo handshakes TLS quando o player pula no arquivo) saem das threads do AvPlayer — pilha de tamanho desconhecido — para uma thread própria; buffers grandes da leitura por Range no heap; cada passo do player vira o "último passo" do diagnóstico de abertura. **Aguardando teste.** Atualização pelo app (a partir do 01.14): baixa, mas "não gravou em /data/pkg". |
| 01.16 | Gravação do PKG baixado: tenta `/data/pkg`, `/data/moonlight/pkg`, `/mnt/usb0`, `/mnt/usb1` e informa o código de cada falha; gravação em blocos de 1 MiB; renomear remove o destino antigo se o sistema recusar; erro da atualização aparece inteiro numa janela. **Testado no PS4 (relato de 11/11):** ao abrir um filme, "sem resposta (0x80410123)" — código de tempo esgotado na leitura (EAGAIN do `SO_RCVTIMEO`): o servidor aceitou a conexão e o pedido, mas não respondeu dentro do limite (15 s para fontes, 20 s para o vídeo). Não é recusa de certificado. Resultado de "Testar vídeo" e da gravação da atualização: não informados. |
| 01.17 | Detalhes do título e links buscados em segundo plano, todas as fontes ao mesmo tempo (uma thread por fonte, 25 s para detalhes, 40 s para links); tela "Opções de reprodução" com todos os links, estado e tempo de cada fonte e o formato provável de cada link (MP4 primeiro, MKV/AVI marcados, P2P/YouTube/externo não suportados); cabeçalhos que a fonte declara (`behaviorHints.proxyHeaders.request`) vão junto ao abrir o vídeo; redirecionamento de https para http aceito só na leitura do arquivo de vídeo; mensagem "conectou, mas o servidor não respondeu em N s"; limite geral das fontes de 15 para 25 s. A verificação de certificado continua ligada. **Relato do PS4 (11/11):** "Testar vídeo" não começou — mensagem de motor de vídeo indisponível (`makeVideoEngine` devolveu nulo: o carregamento do módulo AvPlayer falhou nessa hora; no 01.13 o mesmo módulo tinha chegado a `sceAvPlayerAddSource`). Filmes de domínio público só tinham link P2P ou externo. |
| 01.18 | Módulo AvPlayer carregado uma vez por execução (consulta `sceSysmoduleIsLoaded` antes; código guardado se falhar); "Testar vídeo" virou tela própria em etapas: baixa o MP4 de teste para `/data/moonlight`, toca do HD, repete anotando o log interno do player (`sceAvPlayerSetLogCallback`, assinatura do shadPS4) se falhar, depois toca pela internet — com passos, memória, leituras, quadros e eventos na tela. Registro "Problemas ao reproduzir" (nome, capa, fonte, motivo, detalhes) em Configurações; o player anota recusa e "nenhuma imagem em 25 s". Filmes/Séries: abas por fonte (só a fonte escolhida carrega). Opções de reprodução: P2P/MKV/AVI escondidos com contador (□ mostra); links externos e YouTube viram QR code para o celular (abrir o navegador do PS4 não tem interface verificada). **Aguardando teste.** |

| 02.00 | Visual do Desktop, sem abertura e sem animações. Correção de desempenho: até a 01.60 a interface desenhava direto na memória de vídeo (tipo 3, write-combined), onde cada leitura para misturar cores não passa pelo cache; agora desenha em memória comum e copia pronta. Notificações e pausas de diagnóstico da abertura removidas (cerca de 4 s). Cinema livre (Internet Archive, só H.264) e Cinemeta já vêm ligados. Player redesenha só quando chega imagem nova; guarda e retoma a posição. Aparência escura (padrão) ou clara em Ajustes; área Jogos com aviso "Em produção". **Testado no PS4 (30/12): ficou parado na logo.** Causa provada no binário: `ps4_missing_syms.c` (24/11, a partir da 01.37) definia `floorf`, `log`, `sin`... com `__builtin_*`, que o compilador traduz para uma chamada à própria função (`jmp floorf`): laço eterno no primeiro texto desenhado. `time()` também devolvia 1970. |
| 02.01 | Funções provisórias apagadas (o musl do OpenOrbis tem todas); `tools/ps4/conferir_elf.py` recusa binário com esse defeito; espera da tela com tempo limite; aviso do sistema com o passo se a abertura passar de 20 s. **Testado no PS4 (30/12): abre e navega.** |
| 02.10 | Música igual à do celular: YouTube Music com som (AAC por FAAD2, só na memória), fila na mesma vibe, "Feitas para você", aleatório inteligente, retrospectiva, letra (LRCLIB), stats.fm, artista/álbum/playlist, playlists próprias e player em tela cheia com a capa. Saíram Internet Archive, Jamendo, Openverse, Audius, Deezer, JioSaavn e a conta Google. **Som do YouTube Music: testado no PC com servidor local; aguardando teste no console.** |

## Desempenho

Quadro completo 1920x1080 por software: **7,2 ms no PC** (Xeon 2,3 GHz, 1 thread) depois do cache de arte
e de fundo (antes: 33,5 ms). O Jaguar do PS4 (1,6 GHz) deve ser algumas vezes mais lento: estimativa de
20–35 ms por quadro, ou seja, ~30 fps durante animações — **estimativa, não medição**. O app só redesenha
quando algo muda.

## Firmware / instalação

Firmware do console não informado. O PKG é um "fake PKG" homebrew (PAID 0x3800000000000011) instalado pelo
**GoldHEN → Package Installer** (pendrive ou `/data/pkg`). Nenhuma alteração de firmware é feita.

| 01.19 | Instalação automática religada: ao clicar instalar, o app carrega `libSceAppInstUtil.sprx` com `sceKernelLoadStartModule`, resolve os símbolos com `sceKernelDlsym` e chama `sceAppInstUtilAppInstallPkg`. Nada é linkado no load (evita o crash de abertura). Se qualquer passo falhar, volta a instrução manual. **Aguardando teste no console.** |

## Plugin DevHub (projeto separado)

O Moonlight **não contém** código do DevHub; ele só lê a pasta `/data/devhub/Music` e reaproveita conceitos
já validados ali. Se o plugin GoldHEN do DevHub estiver injetando dentro do Moonlight e atrapalhando, isso se
resolve no **`plugins.ini` do GoldHEN** — removendo o DevHub da seção global ou do titleId do Moonlight —, não
no código deste repositório.
