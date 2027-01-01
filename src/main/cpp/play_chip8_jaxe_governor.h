#pragma once
#include "chip8.h"
#include "libretro.h"
#include <math.h>
#include <stdio.h>
#include <string.h>

typedef struct {
    bool enabled, active, sampled, wait_condition;
    uint16_t wait_pc, condition_pc, busy_end;
    uint8_t wait_reg, ticks;
    unsigned productive, frame_count;
    unsigned long rate;
    unsigned samples[8];
    unsigned sample_count, sample_next;
    char status_path[1024];
} PlayChip8Governor;
static PlayChip8Governor play_chip8_governor;

static unsigned long play_chip8_clamp_rate(double value) {
    if (value < 60.0) return 60;
    if (value > 500000.0) return 500000;
    return (unsigned long)(value + 0.5);
}
static void play_chip8_publish(retro_environment_t env) {
    if (!play_chip8_governor.status_path[0]) {
        const char *directory = NULL;
        if (env && env(RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY, &directory) && directory && *directory)
            snprintf(play_chip8_governor.status_path, sizeof(play_chip8_governor.status_path), "%s/chip8-auto-ips.txt", directory);
    }
    if (play_chip8_governor.status_path[0]) {
        FILE *file = fopen(play_chip8_governor.status_path, "w");
        if (file) { fprintf(file, "%lu\n", play_chip8_governor.rate); fclose(file); }
    }
}
static void play_chip8_auto_configure(bool enabled, unsigned long initial_rate, retro_environment_t env) {
    if (enabled != play_chip8_governor.enabled) {
        play_chip8_governor.enabled = enabled;
        play_chip8_governor.active = false;
        play_chip8_governor.sampled = false;
        play_chip8_governor.wait_condition = false;
        play_chip8_governor.wait_pc = 0;
        play_chip8_governor.condition_pc = 0;
        play_chip8_governor.busy_end = 0;
        play_chip8_governor.productive = 0;
        play_chip8_governor.sample_count = 0;
        play_chip8_governor.sample_next = 0;
    }
    if (!play_chip8_governor.rate || !enabled) play_chip8_governor.rate = initial_rate;
    if (enabled && play_chip8_governor.frame_count == 0) play_chip8_publish(env);
}
static bool play_chip8_is_busy_pc(uint16_t pc) {
    return play_chip8_governor.busy_end > play_chip8_governor.wait_pc &&
        pc >= play_chip8_governor.wait_pc && pc < play_chip8_governor.busy_end;
}
static void play_chip8_auto_reset(unsigned long initial_rate) {
    play_chip8_governor.rate = initial_rate;
    play_chip8_governor.frame_count = 0;
    play_chip8_governor.status_path[0] = '\0';
    play_chip8_governor.active = false;
    play_chip8_governor.sampled = false;
    play_chip8_governor.wait_condition = false;
    play_chip8_governor.wait_pc = 0;
    play_chip8_governor.busy_end = 0;
    play_chip8_governor.productive = 0;
    play_chip8_governor.sample_count = 0;
    play_chip8_governor.sample_next = 0;
}
static void play_chip8_auto_frame(retro_environment_t env) {
    if (!play_chip8_governor.enabled) return;
    if (++play_chip8_governor.frame_count % 120 == 0) play_chip8_publish(env);
}
static bool play_chip8_skip_busy(const CHIP8 *cpu) {
    return play_chip8_governor.enabled && play_chip8_governor.busy_end &&
        cpu->PC == play_chip8_governor.wait_pc && cpu->DT > 0;
}
static bool play_chip8_is_timer_condition(uint16_t op, unsigned reg) {
    unsigned x = (op >> 8) & 15, y = (op >> 4) & 15;
    switch (op >> 12) {
        case 3: case 4: return x == reg && (op & 255) == 0;
        case 5: case 9: return (op & 15) == 0 && (x == reg || y == reg);
        default: return false;
    }
}
static unsigned long play_chip8_auto_observe(CHIP8 *cpu, uint16_t pc, uint16_t op, retro_environment_t env) {
    if (!play_chip8_governor.enabled) return 0;
    bool busy = play_chip8_is_busy_pc(pc);
    if (play_chip8_governor.active && !busy && play_chip8_governor.productive < 10000000)
        ++play_chip8_governor.productive;

    if ((op & 0xf0ff) == 0xf007) {
        play_chip8_governor.wait_pc = pc;
        play_chip8_governor.wait_reg = (op >> 8) & 15;
        play_chip8_governor.wait_condition = false;
    } else if (play_chip8_governor.wait_pc && play_chip8_is_timer_condition(op, play_chip8_governor.wait_reg)) {
        play_chip8_governor.condition_pc = pc;
        play_chip8_governor.wait_condition = true;
    } else if ((op & 0xf000) == 0x1000 && play_chip8_governor.wait_condition &&
               (op & 0x0fff) == play_chip8_governor.wait_pc) {
        play_chip8_governor.busy_end = pc + 2;
        if (play_chip8_governor.active && play_chip8_governor.productive >= 3)
            play_chip8_governor.productive -= 3;
    }

    if ((op & 0xf0ff) == 0xf015) {
        unsigned ticks = cpu->V[(op >> 8) & 15];
        play_chip8_governor.active = ticks > 0;
        play_chip8_governor.sampled = false;
        play_chip8_governor.ticks = (uint8_t)ticks;
        play_chip8_governor.productive = 0;
    }

    if (play_chip8_governor.active && play_chip8_governor.busy_end &&
        pc == play_chip8_governor.condition_pc && cpu->DT == 0 && !play_chip8_governor.sampled &&
        play_chip8_governor.ticks > 0 && play_chip8_governor.productive > 0) {
        double estimate = (double)play_chip8_governor.productive * 60.0 / play_chip8_governor.ticks * 1.20;
        unsigned candidate = (unsigned)play_chip8_clamp_rate(estimate);
        play_chip8_governor.samples[play_chip8_governor.sample_next++ % 8] = candidate;
        if (play_chip8_governor.sample_count < 8) ++play_chip8_governor.sample_count;
        play_chip8_governor.sampled = true;
        if (play_chip8_governor.sample_count >= 3) {
            unsigned sorted[8]; memcpy(sorted, play_chip8_governor.samples, play_chip8_governor.sample_count * sizeof(unsigned));
            for (unsigned i=1;i<play_chip8_governor.sample_count;i++) { unsigned v=sorted[i],j=i; while(j&&sorted[j-1]>v){sorted[j]=sorted[j-1];--j;}sorted[j]=v; }
            unsigned median = sorted[play_chip8_governor.sample_count/2];
            unsigned deviations[8];
            for (unsigned i=0;i<play_chip8_governor.sample_count;i++) deviations[i] = sorted[i] > median ? sorted[i]-median : median-sorted[i];
            for (unsigned i=1;i<play_chip8_governor.sample_count;i++) { unsigned v=deviations[i],j=i; while(j&&deviations[j-1]>v){deviations[j]=deviations[j-1];--j;}deviations[j]=v; }
            double confidence = ((double)play_chip8_governor.sample_count / 6.0);
            if (confidence > 1.0) confidence = 1.0;
            confidence *= 1.0 - (median ? (double)deviations[play_chip8_governor.sample_count/2] / median : 1.0);
            if (confidence < 0.0) confidence = 0.0;
            if (confidence >= 0.35) {
                double blend = 0.35 * confidence;
                unsigned long next = play_chip8_clamp_rate((double)play_chip8_governor.rate * (1.0-blend) + (double)median * blend);
                double delta = fabs((double)next - play_chip8_governor.rate) / (double)play_chip8_governor.rate;
                if (delta >= 0.08) { play_chip8_governor.rate = next; play_chip8_publish(env); return next; }
            }
        }
    }
    return 0;
}
