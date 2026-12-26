cmake_minimum_required(VERSION 3.22.1)
project(tomcerto CXX)

add_library(pitch SHARED pitch_jni.cpp)
target_include_directories(pitch PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${CMAKE_CURRENT_SOURCE_DIR}/vendor)
target_compile_features(pitch PRIVATE cxx_std_17)
# Otimiza mesmo no APK de debug: sem isso o áudio engasga.
target_compile_options(pitch PRIVATE -O3 -ffast-math)
target_link_options(pitch PRIVATE "-Wl,-z,max-page-size=16384")
