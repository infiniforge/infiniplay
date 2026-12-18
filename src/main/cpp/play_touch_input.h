// GPL-3.0-or-later. The touch input scheduled for a single emulated frame.
#pragma once

#include <algorithm>
#include <array>
#include <atomic>
#include <bitset>
#include <cmath>
#include <cstdint>

class PlayTouchInput {
    struct Button {
        int key = 0;
        int rate = 0;
        bool held = false;
        bool latched = false;
        bool tapPending = false;
        double phase = 0;
        double ratePhase = 0;
    };

    struct Axis {
        double displacement = 0;
        std::array<double, 2> remainder{};
        int pulse = 0;

        int sign() const { return (displacement > 0) - (displacement < 0); }

        void set(double value) {
            const int previous = sign();
            displacement = std::clamp(value, -1.0, 1.0);
            if (sign() != previous || !sign()) {
                remainder = {};
                pulse = 0;
            }
        }

        void advance() {
            pulse = 0;
            const int direction = sign();
            if (!direction) return;
            const double duty = std::abs(displacement);
            if (duty >= 1) {
                pulse = direction;
                return;
            }

            auto& fraction = remainder[direction > 0];
            fraction += duty;
            if (fraction >= 1) {
                pulse = direction;
                fraction -= 1;
            }
        }
    };

    // The second digital pad is the Virtual Boy's right D-pad on the existing RetroPad IDs.
    static constexpr std::array<std::array<int, 4>, 4> axesKeys{{
        {{21, 22, 19, 20}}, {{105, 107, 104, 106}}, {{102, 103, 105, 104}}, {{1003, 1004, 1001, 1002}},
    }};
    static constexpr int keyCount = 2512;
    std::array<Button, 64> buttons{};
    std::array<std::array<Axis, 2>, 4> pads{};
    std::bitset<keyCount> frameButtons;
    std::atomic<uint64_t> pressedButtonSlots{0};
    std::atomic<uint64_t> litRateSlots{0};
    std::atomic<uint64_t> directionBits{0};
    double framesPerSecond = 60;

    static bool advancePulse(double& phase, double step) {
        const bool on = phase < .5;
        phase += step;
        if (phase >= 1) phase -= 1;
        return on;
    }

    const Axis* axisFor(int key, int& sign) const {
        const Axis* fallback = nullptr;
        int fallbackSign = 0;
        for (size_t pad = 0; pad < axesKeys.size(); ++pad) {
            for (size_t i = 0; i < axesKeys[pad].size(); ++i) {
                if (axesKeys[pad][i] == key) {
                    const auto* axis = &pads[pad][i / 2];
                    int matchSign = (i % 2) ? 1 : -1;
                    if (axis->sign()) { sign=matchSign; return axis; }
                    if (!fallback) {fallback=axis;fallbackSign=matchSign;}
                }
            }
        }
        sign=fallbackSign;
        return fallback;
    }

public:
    void setFps(double fps) {
        framesPerSecond = std::isfinite(fps) && fps > 0 ? fps : 60;
    }

    void reset() {
        buttons = {};
        pads = {};
        frameButtons.reset();
        directionBits.store(0, std::memory_order_relaxed);
        pressedButtonSlots.store(0, std::memory_order_relaxed);
        litRateSlots.store(0, std::memory_order_relaxed);
    }

    void setButton(int slot, int key, bool held, bool latched, int rate, bool cancelTap) {
        if (slot < 0 || slot >= static_cast<int>(buttons.size()) || key <= 0 || key >= keyCount) return;
        auto& button = buttons[slot];
        if (button.key != key) button = {};
        if (held && !button.held && !button.latched) button.tapPending = true;
        if (cancelTap) button.tapPending = false;
        const auto fireRate = std::clamp(rate, 0, 12);
        if (button.rate != fireRate) button.ratePhase = 0;
        if (button.rate != fireRate || !(button.held || button.latched) || !(held || latched))
            button.phase = 0;
        button.key = key;
        button.held = held;
        button.latched = latched;
        button.rate = fireRate;
    }

    void setPad(int pad, double x, double y, bool fourWay = false) {
        // Defend the final frame scheduler as well as the Java angular gate.
        if (fourWay && x != 0 && y != 0) {
            if (std::abs(x) >= std::abs(y)) y = 0; else x = 0;
        }
        if (pad < 0 || pad >= static_cast<int>(pads.size())) return;
        pads[pad][0].set(std::isfinite(x) ? x : 0);
        pads[pad][1].set(std::isfinite(y) ? y : 0);
    }

    void advance() {
        frameButtons.reset();
        uint64_t pressedSlots = 0;
        uint64_t rateSlots = 0;
        for (size_t slot = 0; slot < buttons.size(); ++slot) {
            auto& button = buttons[slot];
            const bool active = button.held || button.latched;
            bool pressed = active || button.tapPending;
            if (button.rate > 0) {
                // Frequencies count emulated time. Clamp to one on/off cycle per two frames.
                const double step = std::min(.5, button.rate / framesPerSecond);
                if (advancePulse(button.ratePhase, step)) rateSlots |= uint64_t{1} << slot;
                if (active) pressed = advancePulse(button.phase, step) || button.tapPending;
            }
            if (pressed) {
                frameButtons.set(button.key);
                pressedSlots |= uint64_t{1} << slot;
            }
            button.tapPending = false;
        }
        pressedButtonSlots.store(pressedSlots, std::memory_order_relaxed);
        litRateSlots.store(rateSlots, std::memory_order_relaxed);
        uint64_t directions = 0;
        for (size_t lane=0;lane<pads.size();++lane) {
            for (auto& axis : pads[lane]) axis.advance();
            for(size_t axis=0;axis<2;++axis) {
                int pulse=pads[lane][axis].pulse;
                if(pulse) directions |= uint64_t{1} << (lane*4+axis*2+(pulse>0));
            }
        }
        directionBits.store(directions, std::memory_order_relaxed);
    }

    // The UI samples the pressed state of the last emulated frame by control slot.
    uint64_t buttonPressMask() const {
        return pressedButtonSlots.load(std::memory_order_relaxed);
    }

    uint64_t directionMask() const { return directionBits.load(std::memory_order_relaxed); }

    uint64_t fireRateMask() const {
        return litRateSlots.load(std::memory_order_relaxed);
    }

    bool pressed(int key) const {
        if(key>=1001 && key<=1004) {int sign; const auto* axis=axisFor(key,sign);if(axis && axis->pulse==sign)return true;}
        return key > 0 && key < keyCount && frameButtons[key];
    }

    int opposite(int key) const {
        for (const auto& lane : axesKeys)
            for (size_t i = 0; i < lane.size(); ++i)
                if (lane[i] == key) return lane[i ^ 1];
        return 0;
    }

    bool steering(int key) const {
        int sign;
        const auto* axis = axisFor(key, sign);
        return axis && axis->sign();
    }

    bool direction(int key, bool held, bool oppositeHeld) const {
        int sign;
        const auto* axis = axisFor(key, sign);
        if (!axis || !axis->sign()) return held;
        // Hardware or a conventional held button owns the axis while pressed.
        if (held || oppositeHeld) return held && !oppositeHeld;
        return axis->pulse == sign;
    }
};

extern PlayTouchInput playTouchInput;

extern std::atomic<uint64_t> playEmulatedFrames;
