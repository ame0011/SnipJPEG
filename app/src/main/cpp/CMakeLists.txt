cmake_minimum_required(VERSION 3.22.1)
project("snipjpeg" C)

include(ExternalProject)

set(LJT_SRC ${CMAKE_CURRENT_SOURCE_DIR}/libjpeg-turbo)
set(LJT_BUILD ${CMAKE_CURRENT_BINARY_DIR}/libjpeg-turbo-build)

# libjpeg-turbo は add_subdirectory() での統合を明示的に禁止している（公式方針: ExternalProject_Add）。
# NDK ツールチェーンと ABI を内側 configure へ転送し、Android 向け静的ライブラリをビルドさせる。
ExternalProject_Add(libjpeg_turbo
  SOURCE_DIR "${LJT_SRC}"
  BINARY_DIR "${LJT_BUILD}"
  DOWNLOAD_COMMAND ""
  CONFIGURE_COMMAND
    "${CMAKE_COMMAND}" -S "${LJT_SRC}" -B "${LJT_BUILD}"
    -G Ninja
    "-DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}"
    "-DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}"
    "-DANDROID_ABI=${ANDROID_ABI}"
    "-DANDROID_PLATFORM=${ANDROID_PLATFORM}"
    "-DCMAKE_BUILD_TYPE=${CMAKE_BUILD_TYPE}"
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON
    -DENABLE_SHARED=FALSE
    -DENABLE_STATIC=TRUE
    -DWITH_TURBOJPEG=FALSE
    -DWITH_TOOLS=FALSE
    -DWITH_TESTS=FALSE
  BUILD_COMMAND "${CMAKE_COMMAND}" --build "${LJT_BUILD}" --config "${CMAKE_BUILD_TYPE}"
  INSTALL_COMMAND ""
  BUILD_BYPRODUCTS "${LJT_BUILD}/libjpeg.a"
)

# transupp.c（ロスレス変換サポート）は上流 CMake では jpeg ライブラリ Targets に
# 含まれないため、ここで直接コンパイルする
add_library(snipjpeg SHARED snipjpeg_jni.c "${LJT_SRC}/src/transupp.c")
add_dependencies(snipjpeg libjpeg_turbo)
target_link_libraries(snipjpeg PRIVATE "${LJT_BUILD}/libjpeg.a" log)
# jpeglib.h / transupp.h はソースツリー、生成された jconfig.h は内部ビルドディレクトリ
target_include_directories(snipjpeg PRIVATE "${LJT_SRC}/src" "${LJT_BUILD}")
