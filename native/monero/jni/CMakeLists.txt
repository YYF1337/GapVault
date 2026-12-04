cmake_minimum_required(VERSION 3.5)

# Included from the Monero source tree so the wallet2 target and its global
# compile definitions are visible.

add_library(gapvault_monero SHARED gapvault_monero.cpp)

set_target_properties(gapvault_monero PROPERTIES
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/gapvault"
    # 16 KB page-size devices (Android 15+) require matching ELF segment alignment.
    LINK_FLAGS "-Wl,-z,max-page-size=16384")

target_include_directories(gapvault_monero PRIVATE
    "${CMAKE_SOURCE_DIR}/src"
    "${CMAKE_SOURCE_DIR}/contrib/epee/include"
    "${CMAKE_SOURCE_DIR}/external/easylogging++"
    "${CMAKE_SOURCE_DIR}/external/rapidjson/include")

find_library(ANDROID_LOG_LIB log)
if(NOT ANDROID_LOG_LIB)
    set(ANDROID_LOG_LIB log)
endif()

target_link_libraries(gapvault_monero PRIVATE
    wallet
    mnemonics
    ${ANDROID_LOG_LIB})
