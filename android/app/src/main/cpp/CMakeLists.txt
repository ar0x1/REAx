cmake_minimum_required(VERSION 3.22.1)
project(arq0n_native LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

find_library(log-lib log)

# --------------------------------------------------------------------------
# 1. Needle 3 Action Engine (Cactus Compute static libcactus.a)
# --------------------------------------------------------------------------
set(CACTUS_PREBUILT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}")
set(CACTUS_LIB "${CACTUS_PREBUILT_DIR}/libcactus.a")
set(CACTUS_HEADER "${CACTUS_PREBUILT_DIR}/cactus.h")

add_library(arq0n_needle SHARED needle_jni.cpp)

if(EXISTS "${CACTUS_LIB}" AND EXISTS "${CACTUS_HEADER}")
    message(STATUS "Linking real Cactus/Needle 3 static engine: ${CACTUS_LIB}")
    add_library(cactus_engine STATIC IMPORTED)
    set_target_properties(cactus_engine PROPERTIES IMPORTED_LOCATION "${CACTUS_LIB}")
    target_include_directories(arq0n_needle PRIVATE "${CACTUS_PREBUILT_DIR}")
    target_compile_definitions(arq0n_needle PRIVATE HAS_CACTUS_ENGINE=1)
    target_link_libraries(arq0n_needle
        -Wl,--whole-archive cactus_engine -Wl,--no-whole-archive
        ${log-lib}
        m
        dl
        android
    )
else()
    message(WARNING "libcactus.a not found at ${CACTUS_LIB}; building without Cactus native engine.")
    target_compile_definitions(arq0n_needle PRIVATE HAS_CACTUS_ENGINE=0)
    target_link_libraries(arq0n_needle ${log-lib})
endif()

# --------------------------------------------------------------------------
# 2. Qwen3-0.6B Q4_K_M Chat Engine (llama.cpp static C API)
# --------------------------------------------------------------------------
set(LLAMA_SRC_DIR "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp")
add_library(arq0n_qwen SHARED qwen_jni.cpp)

if(EXISTS "${LLAMA_SRC_DIR}/include/llama.h")
    message(STATUS "Building real llama.cpp static engine for Qwen3-0.6B Q4_K_M from ${LLAMA_SRC_DIR}")
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
    set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
    set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

    add_subdirectory("${LLAMA_SRC_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/build-llama" EXCLUDE_FROM_ALL)

    target_include_directories(arq0n_qwen PRIVATE
        "${LLAMA_SRC_DIR}/include"
        "${LLAMA_SRC_DIR}/ggml/include"
    )
    target_compile_definitions(arq0n_qwen PRIVATE HAS_LLAMA_ENGINE=1)
    target_link_libraries(arq0n_qwen
        llama
        ${log-lib}
        m
        dl
        android
    )
else()
    message(WARNING "llama.cpp not found at ${LLAMA_SRC_DIR}; building without Qwen3 chat engine.")
    target_compile_definitions(arq0n_qwen PRIVATE HAS_LLAMA_ENGINE=0)
    target_link_libraries(arq0n_qwen ${log-lib})
endif()
