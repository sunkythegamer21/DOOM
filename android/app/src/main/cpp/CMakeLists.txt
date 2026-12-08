cmake_minimum_required(VERSION 3.18)
project(doom C)

set(ENGINE ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../linuxdoom-1.10)

# every engine file except the Linux/X11 ones (i_*.c)
file(GLOB ENGINE_SOURCES ${ENGINE}/*.c)
list(FILTER ENGINE_SOURCES EXCLUDE REGEX "/i_[a-z]+\\.c$")

add_library(doom SHARED
    ${ENGINE_SOURCES}
    and_main.c and_video.c and_sound.c jni_bridge.c)

target_include_directories(doom PRIVATE ${ENGINE} ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_definitions(doom PRIVATE NORMALUNIX DOOM_TOUCH)
# 1997 code: C89, signed chars, wrapping integer math, loose aliasing
target_compile_options(doom PRIVATE
    -std=gnu89 -fsigned-char -fwrapv -fno-strict-aliasing -fcommon
    "SHELL:-include alloca.h" "SHELL:-include ctype.h"
    "SHELL:-include stdlib.h" "SHELL:-include string.h"
    -w)
# 16 KB page support (Android 15+)
target_link_options(doom PRIVATE -Wl,-z,max-page-size=16384)
target_link_libraries(doom m)
