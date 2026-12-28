#!/usr/bin/env bash
# Percorre a versão de PS4 num computador com internet (mesmo código, só a tela e o controle são simulados).
set -u
O=/tmp/ps4; mkdir -p $O/sb/data/moonlight/music
ffmpeg -loglevel error -y -f lavfi -i "sine=440:duration=60" -metadata title="Primeira Volta" -metadata artist="Cometa" -metadata album="Teste" $O/sb/data/moonlight/music/a.mp3
export ML_NAME=ps4
go() { timeout 240 ./build-host/moonlight_host $O/sb assets $O "$1" 2>&1 | grep -v "^saved\|^\[notify" | sort | uniq -c | tail -25; }
go "wait:14000 shot:00_primeira_vez" | tee $O/registro.txt
go "wait:9000 shot:01_inicio down wait:4000 shot:02_inicio_lista r2 wait:6000 shot:03_musica r2 wait:7000 shot:04_filmes r1 wait:9000 shot:05_cinema_livre x wait:5000 shot:06_ficha_livre x wait:9000 shot:07_links o o r2 wait:8000 shot:08_series x wait:7000 shot:09_serie down down down wait:3000 shot:10_episodios" | tee -a $O/registro.txt
go "wait:3000 search:star+wars wait:9000 shot:11_busca o r2 wait:2000 search:daft+punk wait:9000 shot:12_busca_musica x wait:6000 shot:13_tocando r2 wait:3000 shot:14_filmes_tocando r2 r2 r2 wait:300 shot:15_jogos r2 down x wait:500 shot:16_ajustes_claro r2 wait:6000 shot:17_claro_inicio r2 wait:3000 shot:18_claro_musica r2 wait:4000 x wait:6000 shot:19_claro_ficha" | tee -a $O/registro.txt
rm -rf $O/sb
