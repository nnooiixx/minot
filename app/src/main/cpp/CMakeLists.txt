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

find_library(ANDROID_LOG_LIB log)
find_library(ANDROID_LIB android)

# Construit une bibliothèque JNI complète. Quand « march » est fourni, le backend CPU de ggml est
# recompilé avec ces instructions : la version de base reste compatible avec tous les ARMv8,
# les autres ne sont chargées qu’après vérification du processeur (voir WhisperNative.kt).
function(minot_whisper_variant name march)
    add_library(${name} SHARED
        minot_whisper.cpp
        ${whispercpp_SOURCE_DIR}/src/whisper.cpp
        ${whispercpp_SOURCE_DIR}/src/aneforge/whisper-aneforge.cpp
    )
    target_compile_features(${name} PRIVATE cxx_std_17)
    target_compile_definitions(${name} PRIVATE GGML_USE_CPU WHISPER_VERSION="1.9.6")
    target_include_directories(${name} PRIVATE
        ${whispercpp_SOURCE_DIR}
        ${whispercpp_SOURCE_DIR}/include
        ${whispercpp_SOURCE_DIR}/src
        ${whispercpp_SOURCE_DIR}/ggml/include
        ${whispercpp_SOURCE_DIR}/ggml/src
        ${whispercpp_SOURCE_DIR}/ggml/src/ggml-cpu
    )
    if(march)
        foreach(origin ggml ggml-cpu)
            get_target_property(files ${origin} SOURCES)
            get_target_property(folder ${origin} SOURCE_DIR)
            get_target_property(definitions ${origin} COMPILE_DEFINITIONS)
            foreach(file IN LISTS files)
                if(NOT IS_ABSOLUTE "${file}")
                    set(file "${folder}/${file}")
                endif()
                if(file MATCHES "[.](c|cpp|S)$")
                    list(APPEND sources "${file}")
                endif()
            endforeach()
            if(definitions)
                list(APPEND flags ${definitions})
            endif()
        endforeach()
        add_library(${name}_cpu STATIC ${sources})
        target_compile_features(${name}_cpu PRIVATE c_std_11 cxx_std_17)
        target_compile_definitions(${name}_cpu PRIVATE ${flags} GGML_USE_CPU _GNU_SOURCE GGML_SCHED_MAX_COPIES=4)
        target_compile_options(${name}_cpu PRIVATE ${march} $<$<NOT:$<CONFIG:Debug>>:-O3>)
        target_include_directories(${name}_cpu PRIVATE
            ${whispercpp_SOURCE_DIR}/ggml/include
            ${whispercpp_SOURCE_DIR}/ggml/src
            ${whispercpp_SOURCE_DIR}/ggml/src/ggml-cpu
        )
        find_package(Threads REQUIRED)
        target_link_libraries(${name}_cpu PRIVATE ggml-base Threads::Threads)
        target_link_libraries(${name} PRIVATE ${name}_cpu ggml-base)
    else()
        target_link_libraries(${name} PRIVATE ggml)
    endif()
    if(ANDROID)
        target_link_libraries(${name} PRIVATE ${ANDROID_LOG_LIB} ${ANDROID_LIB})
    endif()
    target_compile_options(${name} PRIVATE -ffunction-sections -fdata-sections)
    target_link_options(${name} PRIVATE
        "-Wl,-z,max-page-size=16384"
        $<$<NOT:$<CONFIG:Debug>>:-Wl,--gc-sections>
    )
endfunction()

minot_whisper_variant(minot_whisper "")
if(ANDROID_ABI STREQUAL "arm64-v8a")
    minot_whisper_variant(minot_whisper_v82 "-march=armv8.2-a+dotprod+fp16")
    minot_whisper_variant(minot_whisper_v86 "-march=armv8.6-a+dotprod+fp16+i8mm")
endif()
