#!/usr/bin/env python3
"""Create an app-owned JAXE frontend adapter with CHIP-8 speed regulation."""
from pathlib import Path
import sys
source, output = map(Path, sys.argv[1:3])
text = source.read_text()
def replace_once(old, new, label):
    global text
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"Expected one {label} anchor in pinned JAXE, found {count}")
    text = text.replace(old, new, 1)
replace_once('#include "chip8.h"', '#include "chip8.h"\n#include "play_chip8_jaxe_governor.h"', 'include')
replace_once('''    {
\t"jaxe_cpu_requency",
\t"CPU frequency; 1000|1500|2000|3000|5000|10000|25000|50000|100000|800|750|600|500|400|300",
    },''', '''    {
        "infiniplay_chip8_auto",
        "Automatic speed; enabled|disabled",
    },
    {
\t"jaxe_cpu_requency",
\t"CPU frequency; 1000|1500|2000|3000|5000|10000|25000|50000|100000|800|750|600|500|400|300",
    },''', 'automatic speed option')
insert = '''static bool get_chip8_auto_var(void)
{
    struct retro_variable var = {"infiniplay_chip8_auto", NULL};
    return environ_cb(RETRO_ENVIRONMENT_GET_VARIABLE, &var) && var.value && strcmp(var.value, "enabled") == 0;
}

'''
replace_once('static unsigned long get_cpu_freq_var(unsigned long def)\n{', insert + 'static unsigned long get_cpu_freq_var(unsigned long def)\n{', 'auto variable reader')
replace_once('''    chip8_init_with_vars();
    chip8_load_font(&chip8);''', '''    chip8_init_with_vars();
    play_chip8_auto_reset(chip8.cpu_freq);
    chip8_load_font(&chip8);''', 'ROM reset')
replace_once('''    input_poll_cb();

    for (int i = 0; i < 16; i++)''', '''    play_chip8_auto_configure(get_chip8_auto_var(), chip8.cpu_freq, environ_cb);
    if (play_chip8_governor.enabled && chip8.cpu_freq != play_chip8_governor.rate)
        chip8_set_cpu_freq(&chip8, play_chip8_governor.rate);

    input_poll_cb();

    for (int i = 0; i < 16; i++)''', 'runtime auto configuration')
replace_once('''\tchip8.total_cycle_time = cycle_step;
\tchip8_execute(&chip8);
\tif (chip8.timer_freq != chip8.refresh_freq)''', '''\tchip8.total_cycle_time = cycle_step;
        uint16_t profile_pc = chip8.PC;
        uint16_t profile_op = ((uint16_t)chip8.RAM[profile_pc] << 8) | chip8.RAM[profile_pc + 1];
        if (play_chip8_skip_busy(&chip8)) break;
\tchip8_execute(&chip8);
        unsigned long learned = play_chip8_auto_observe(&chip8, profile_pc, profile_op, environ_cb);
        if (learned) chip8_set_cpu_freq(&chip8, learned);
\tif (chip8.timer_freq != chip8.refresh_freq)''', 'instruction profiling point')
replace_once('''    // Output video
    draw_display();''', '''    play_chip8_auto_frame(environ_cb);

    // Output video
    draw_display();''', 'frame telemetry')
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(text)
