cmake_minimum_required(VERSION 3.22.1)
project(minot_llama LANGUAGES C CXX)
include(FetchContent)

set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# Un fichier par famille de processeur et un pour le GPU : ggml charge seulement ceux que le téléphone accepte.
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
foreach(part COMMON TESTS TOOLS EXAMPLES SERVER APP)
    set(LLAMA_BUILD_${part} OFF CACHE BOOL "" FORCE)
endforeach()
# Lecture des images, sans les outils en ligne de commande ni la vidéo.
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
set(MTMD_VIDEO OFF CACHE BOOL "" FORCE)

if(ANDROID)
    # Noyaux d’Arm (KleidiAI), utilisés seulement par les processeurs qui ont les instructions voulues.
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
    FetchContent_Declare(opencl_headers
        GIT_REPOSITORY https://github.com/KhronosGroup/OpenCL-Headers.git
        GIT_TAG v2025.07.22
        GIT_SHALLOW TRUE
        SOURCE_SUBDIR _minot_no_add_subdirectory)
    FetchContent_MakeAvailable(opencl_headers)
    # Bibliothèque vide qui porte le nom et les symboles d’OpenCL. Elle n’entre pas dans l’application.
    file(STRINGS ${opencl_headers_SOURCE_DIR}/CL/cl.h names REGEX "^cl[A-Z][A-Za-z0-9]+\\(")
    set(body "")
    foreach(name IN LISTS names)
        string(REGEX MATCH "^cl[A-Za-z0-9]+" name "${name}")
        string(APPEND body "void ${name}(void) {}\n")
    endforeach()
    file(WRITE ${CMAKE_BINARY_DIR}/stub/opencl.c "${body}")
    add_library(OpenCL SHARED ${CMAKE_BINARY_DIR}/stub/opencl.c)
    set_target_properties(OpenCL PROPERTIES LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/stub)
    set(OpenCL_INCLUDE_DIR ${opencl_headers_SOURCE_DIR} CACHE PATH "" FORCE)
    set(OpenCL_LIBRARY ${CMAKE_BINARY_DIR}/stub/libOpenCL.so CACHE FILEPATH "" FORCE)
    set(GGML_OPENCL ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_EMBED_KERNELS ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_USE_ADRENO_KERNELS ON CACHE BOOL "" FORCE)
    # Noyaux propriétaires de Qualcomm, sans effet sur l’Adreno 830.
    set(GGML_OPENCL_USE_ADRENO_BIN_KERNELS OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL_ADRENO_BIN_KERNELS_FETCH OFF CACHE BOOL "" FORCE)
endif()

FetchContent_Declare(llamacpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG v1.2.0
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(llamacpp)

add_library(minot_llama SHARED minot_llama.cpp)
target_compile_features(minot_llama PRIVATE cxx_std_17)
target_link_libraries(minot_llama PRIVATE llama ggml mtmd)
if(ANDROID)
    add_dependencies(ggml-opencl OpenCL)
    # Le calcul cède le GPU à l’affichage : ggml ne sait pas le demander, on complète sa création de contexte.
    target_sources(ggml-opencl PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/polite_gpu.c)
    target_link_options(ggml-opencl PRIVATE "-Wl,--wrap=clCreateContext")
    target_link_libraries(minot_llama PRIVATE log)
    target_link_options(minot_llama PRIVATE "-Wl,-z,max-page-size=16384")
else()
    find_package(JNI REQUIRED)
    target_include_directories(minot_llama PRIVATE ${JNI_INCLUDE_DIRS})
endif()
# Les moteurs sont chargés à l’exécution : rien d’autre ne demande leur construction.
foreach(name ggml-opencl ggml-cpu)
    if(TARGET ${name})
        add_dependencies(minot_llama ${name})
    endif()
endforeach()
get_property(all DIRECTORY ${llamacpp_SOURCE_DIR}/ggml/src PROPERTY BUILDSYSTEM_TARGETS)
foreach(name IN LISTS all)
    if(name MATCHES "^ggml-cpu-")
        get_target_property(kind ${name} TYPE)
        if(kind MATCHES "MODULE|SHARED")
            add_dependencies(minot_llama ${name})
        endif()
    endif()
endforeach()
