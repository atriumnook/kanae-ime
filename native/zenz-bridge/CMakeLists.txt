cmake_minimum_required(VERSION 3.22)
project(kanae_zenz C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)

# 使うのは CPU での推論だけ。変換や画像の道具、GPU、サーバーは入れない
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
add_subdirectory(${LLAMA_DIR} llama EXCLUDE_FROM_ALL)

add_library(kanae_zenz SHARED kanae_zenz.cc)
target_link_libraries(kanae_zenz PRIVATE llama)
target_link_options(kanae_zenz PRIVATE
    -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.lds -Wl,--gc-sections -Wl,--exclude-libs,ALL
    -Wl,-z,max-page-size=16384 -static-libstdc++)
if(ANDROID)
    target_link_libraries(kanae_zenz PRIVATE log)
endif()
add_executable(diagnose EXCLUDE_FROM_ALL diagnose.cc)
target_link_libraries(diagnose PRIVATE llama)
