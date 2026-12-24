cmake_minimum_required(VERSION 3.22.1)
project(arq0n_needle LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CACTUS_PREBUILT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}")
set(CACTUS_LIB "${CACTUS_PREBUILT_DIR}/libcactus.a")
set(CACTUS_HEADER "${CACTUS_PREBUILT_DIR}/cactus.h")

add_library(arq0n_needle SHARED needle_jni.cpp)

find_library(log-lib log)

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
