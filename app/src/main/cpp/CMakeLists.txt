cmake_minimum_required(VERSION 3.22)
project(onyx_discord CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Das Discord Social SDK kommt als Prefab-Paket aus libs/discord_partner_sdk.aar (siehe README).
find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(onyx_discord SHARED discord_presence.cpp)
target_link_libraries(onyx_discord discord_partner_sdk::discord_partner_sdk log)
