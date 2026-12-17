// Auto-generated. Super Gatling frame manifest.
#pragma once
#include <cstdint>
namespace SGData {
struct FormFrames { const char* name; int idle; int attack; int ult; };
inline constexpr FormFrames kForms[] = {
    { "FIRE",   31, 31, 10 },
    { "SNOW",   31, 31, 10 },
    { "GOO",    31, 31, 10 },
    { "ELEC",   31, 31, 10 },
    { "PRIMAL", 31, 31, 10 },
    { "TRIPLE", 31, 31, 10 },
    { "NORMAL", 31, 31, 10 },
};
inline constexpr int kFormCount = 7;
inline constexpr int kFps = 12;
}