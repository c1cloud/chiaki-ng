#pragma once
#include <atomic>
#include <cstdint>

// One render writer and one GUI timer. A redraw of the same surface is not video.
class C1FrameProgress {
    std::atomic<std::uint64_t> generation{0};
    std::uint64_t sampled = 0;
    std::int64_t lastSwap = 0;
    std::uint64_t signature = 0;
    bool seen = false;
public:
    void rendered(bool direct, bool incoming, std::uint64_t id) {
        if (direct ? !incoming : (seen && id == signature))
            return;
        signature = id;
        seen = true;
        generation.fetch_add(1, std::memory_order_relaxed);
    }

    bool advanced(std::int64_t swap) {
        const auto current = generation.load(std::memory_order_relaxed);
        if (!swap || swap == lastSwap || current == sampled)
            return false;
        sampled = current;
        lastSwap = swap;
        return true;
    }
};
