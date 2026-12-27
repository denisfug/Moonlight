# Cross-compilação Windows via MinGW-w64 (x86_64).
# Uso: cmake -B build-win -DCMAKE_TOOLCHAIN_FILE=cmake/mingw-w64-toolchain.cmake -DML_WIN=1 -DML_NO_MPV=1 ..
#
# Requer: g++-mingw-w64-x86-64-posix (ou outro variante posix/win32) e o SDK
# de desenvolvimento do SDL2 para mingw (SDL2-devel-<versao>-mingw.tar.gz,
# extraído dentro do sysroot do mingw em /usr/x86_64-w64-mingw32/{include,lib}).
# Ver docs/BUILD_GUIDE.md para o passo a passo completo.

set(CMAKE_SYSTEM_NAME Windows)
set(CMAKE_SYSTEM_PROCESSOR x86_64)

set(TOOLCHAIN_PREFIX x86_64-w64-mingw32)
set(CMAKE_C_COMPILER   ${TOOLCHAIN_PREFIX}-gcc)
set(CMAKE_CXX_COMPILER ${TOOLCHAIN_PREFIX}-g++)
set(CMAKE_RC_COMPILER  ${TOOLCHAIN_PREFIX}-windres)

set(CMAKE_FIND_ROOT_PATH /usr/${TOOLCHAIN_PREFIX})
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_PACKAGE ONLY)

# Binário estático do runtime mingw/libstdc++/libgcc: evita depender de
# DLLs do MinGW no PC do usuário (que não as tem instaladas).
set(CMAKE_EXE_LINKER_FLAGS "${CMAKE_EXE_LINKER_FLAGS} -static -static-libgcc -static-libstdc++ -Wl,--stack,16777216")
