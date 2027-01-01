#!/usr/bin/env python3
"""Prepare an app-owned Cadmium source view with save-state wait accessors."""
from pathlib import Path
import sys

header_source, cpp_source, destination = map(Path, sys.argv[1:4])
header = header_source.read_text()
marker = "    bool waiting() const { return _waitingForKey || _waitingForRelease; }\n"
bridge = marker + """    void snapshotWaitState(bool& key, bool& release, std::uint8_t& reg) const {
        key = _waitingForKey;
        release = _waitingForRelease;
        reg = _waitRegister;
    }
    void restoreWaitState(bool key, bool release, std::uint8_t reg) {
        _waitingForKey = key;
        _waitingForRelease = release;
        _waitRegister = reg;
    }
"""
if header.count(marker) != 1:
    raise SystemExit("Cadmium wait-state insertion point changed")
destination.mkdir(parents=True, exist_ok=True)
(destination / header_source.name).write_text(header.replace(marker, bridge))
(destination / cpp_source.name).write_text(cpp_source.read_text())
