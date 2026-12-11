cmake_minimum_required(VERSION 3.22.1)

project("ndrarecorder")

add_library(
    ndrarecorder_native
    SHARED
    native-lib.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    ndrarecorder_native
    ${log-lib}
)
