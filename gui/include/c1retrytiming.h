#pragma once
#include <chrono>

// QTimer accepts chrono durations. Preserve the unit through to the call so
// the 20-second connection window cannot become a six-millisecond retry loop.
namespace C1RetryTiming {
inline constexpr std::chrono::milliseconds window = std::chrono::seconds(20);
inline constexpr std::chrono::milliseconds delay = window / 3;
}
