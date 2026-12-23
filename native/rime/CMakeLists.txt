cmake_minimum_required(VERSION 3.22)
project(trilingual_rime_android LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(NOT DEFINED RIME_SOURCE OR NOT DEFINED RIME_PREFIX OR NOT DEFINED BOOST_SOURCE)
  message(FATAL_ERROR "RIME_SOURCE, RIME_PREFIX, and BOOST_SOURCE are required")
endif()

# Boost is consumed from its official CMake release. Limit the graph to librime's dependencies.
set(BOOST_INCLUDE_LIBRARIES
    algorithm crc dll interprocess range regex scope_exit signals2 utility uuid)
add_subdirectory("${BOOST_SOURCE}" boost EXCLUDE_FROM_ALL)

# librime's portable build uses find modules for these dependencies. They were installed into the
# per-ABI prefix by tools/build-rime-android.sh, so no host library can accidentally leak into the APK.
list(PREPEND CMAKE_PREFIX_PATH "${RIME_PREFIX}")
list(PREPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_LIST_DIR}/cmake")
list(PREPEND CMAKE_MODULE_PATH "${RIME_SOURCE}/cmake")
set(YamlCpp_INCLUDE_PATH "${RIME_PREFIX}/include" CACHE PATH "" FORCE)
set(YamlCpp_NEW_API "${RIME_PREFIX}/include" CACHE PATH "" FORCE)
set(YamlCpp_LIBRARY "${RIME_PREFIX}/lib/libyaml-cpp.a" CACHE FILEPATH "" FORCE)
set(LevelDb_INCLUDE_PATH "${RIME_PREFIX}/include" CACHE PATH "" FORCE)
set(LevelDb_LIBRARY "${RIME_PREFIX}/lib/libleveldb.a" CACHE FILEPATH "" FORCE)
set(Marisa_INCLUDE_PATH "${RIME_PREFIX}/include" CACHE PATH "" FORCE)
set(Marisa_LIBRARY "${RIME_PREFIX}/lib/libmarisa.a" CACHE FILEPATH "" FORCE)
set(Opencc_INCLUDE_PATH "${RIME_PREFIX}/include" CACHE PATH "" FORCE)
set(Opencc_LIBRARY "${RIME_PREFIX}/lib/libopencc.a" CACHE FILEPATH "" FORCE)
set(X11Keysym "${RIME_SOURCE}/include" CACHE PATH "" FORCE)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_DATA OFF CACHE BOOL "" FORCE)
set(BUILD_SAMPLE OFF CACHE BOOL "" FORCE)
set(BUILD_TEST OFF CACHE BOOL "" FORCE)
set(BUILD_SEPARATE_LIBS OFF CACHE BOOL "" FORCE)
set(ENABLE_LOGGING OFF CACHE BOOL "" FORCE)
set(ENABLE_EXTERNAL_PLUGINS OFF CACHE BOOL "" FORCE)
set(ENABLE_TIMESTAMP OFF CACHE BOOL "" FORCE)
add_subdirectory("${RIME_SOURCE}" librime)

add_library(trilingual_rime SHARED trilingual_rime_jni.cpp)
target_include_directories(trilingual_rime PRIVATE
    "${RIME_SOURCE}/src"
    "${RIME_SOURCE}/include"
    "${CMAKE_BINARY_DIR}/librime/src")
target_link_libraries(trilingual_rime PRIVATE rime-static android log)
target_link_options(trilingual_rime PRIVATE "-Wl,--exclude-libs,ALL")
