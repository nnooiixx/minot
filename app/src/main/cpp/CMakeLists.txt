cmake_minimum_required(VERSION 3.22.1)
project(minot_whisper LANGUAGES C CXX)

include(FetchContent)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_FATAL_WARNINGS OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    whispercpp
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.9.6
    GIT_SHALLOW TRUE
    SOURCE_SUBDIR _minot_no_add_subdirectory
)
FetchContent_MakeAvailable(whispercpp)

FetchContent_Declare(
    ggml
    SOURCE_DIR ${whispercpp_SOURCE_DIR}/ggml
)
FetchContent_MakeAvailable(ggml)

add_library(minot_whisper SHARED
    minot_whisper.cpp
    ${whispercpp_SOURCE_DIR}/src/whisper.cpp
    ${whispercpp_SOURCE_DIR}/src/aneforge/whisper-aneforge.cpp
)

target_compile_features(minot_whisper PRIVATE cxx_std_17)
target_compile_definitions(minot_whisper PRIVATE GGML_USE_CPU WHISPER_VERSION="1.9.6")
target_include_directories(minot_whisper PRIVATE
    ${whispercpp_SOURCE_DIR}
    ${whispercpp_SOURCE_DIR}/include
    ${whispercpp_SOURCE_DIR}/src
    ${whispercpp_SOURCE_DIR}/ggml/include
    ${whispercpp_SOURCE_DIR}/ggml/src
    ${whispercpp_SOURCE_DIR}/ggml/src/ggml-cpu
)

find_library(ANDROID_LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(minot_whisper PRIVATE
    ggml
    ${ANDROID_LOG_LIB}
    ${ANDROID_LIB}
)

target_compile_options(minot_whisper PRIVATE
    $<$<CONFIG:Release>:-O3>
    $<$<CONFIG:Release>:-ffunction-sections>
    $<$<CONFIG:Release>:-fdata-sections>
)
target_link_options(minot_whisper PRIVATE
    "-Wl,-z,max-page-size=16384"
    $<$<CONFIG:Release>:-Wl,--gc-sections>
)
