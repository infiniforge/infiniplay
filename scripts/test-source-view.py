#!/usr/bin/env python3
"""Regression checks for deleted upstream build inputs, without changing vendor worktrees."""
from pathlib import Path
from importlib import util
import os, subprocess, tempfile, unittest
ROOT = Path(__file__).resolve().parents[1]
(ROOT/'build').mkdir(exist_ok=True)
spec = util.spec_from_file_location('source_view', ROOT/'scripts/source-view.py')
V = util.module_from_spec(spec);spec.loader.exec_module(V)

def git(root, *args):
    return subprocess.check_output(['git', '-C', str(root), *args], stderr=subprocess.STDOUT)

def repository(path):
    path.mkdir()
    git(path, 'init', '-q')
    git(path, 'config', 'commit.gpgsign', 'false')
    git(path, 'config', 'core.hooksPath', '.git/hooks')
    git(path, 'config', 'user.name', 'Source view test')
    git(path, 'config', 'user.email', 'test@example.invalid')
    return path

def commit(path):
    git(path, 'add', '.')
    git(path, 'commit', '-qm', 'Original test inputs')

class SourceViewTests(unittest.TestCase):
    def test_nested_missing_inputs_live_edits_and_reuse(self):
        with tempfile.TemporaryDirectory(prefix='source-view-test-', dir=ROOT/'build') as folder:
            base=Path(folder);nested=repository(base/'nested')
            (nested/'build/cmake').mkdir(parents=True)
            (nested/'build/cmake/CMakeLists.txt').write_text('original zstd build')
            commit(nested)
            source=repository(base/'source')
            (source/'dist/installer').mkdir(parents=True)
            (source/'dist/installer/CMakeLists.txt').write_text('original installer')
            (source/'dist/live.txt').write_text('original')
            (source/'run.sh').write_text('#!/bin/sh\n');(source/'run.sh').chmod(0o755)
            (source/'alias').symlink_to('run.sh')
            git(source, '-c', 'protocol.file.allow=always', 'submodule', 'add', '-q', str(nested), 'externals/zstd')
            commit(source)
            (source/'dist/installer/CMakeLists.txt').unlink()
            (source/'externals/zstd/build/cmake/CMakeLists.txt').unlink()
            (source/'run.sh').unlink();(source/'alias').unlink()
            (source/'dist/live.txt').write_text('local edit retained')
            before=git(source,'diff','--binary')+git(source/'externals/zstd','diff','--binary')
            view=V.source_view(source,base/'generated')
            self.assertEqual((view/'dist/installer/CMakeLists.txt').read_text(),'original installer')
            self.assertEqual((view/'externals/zstd/build/cmake/CMakeLists.txt').read_text(),'original zstd build')
            self.assertEqual((view/'dist/live.txt').read_text(),'local edit retained')
            self.assertTrue((view/'run.sh').stat().st_mode & 0o111)
            self.assertEqual(os.readlink(view/'alias'),'run.sh')
            timestamp=(view/'run.sh').stat().st_mtime_ns
            V.source_view(source,base/'generated')
            self.assertEqual((view/'run.sh').stat().st_mtime_ns,timestamp)
            self.assertEqual(before,git(source,'diff','--binary')+git(source/'externals/zstd','diff','--binary'))
            (source/'dist/new.txt').write_text('new live child')
            V.source_view(source,base/'generated')
            self.assertEqual((view/'dist/new.txt').read_text(),'new live child')
            (base/'generated.json').write_text('interrupted metadata')
            V.source_view(source,base/'generated')
            self.assertEqual((view/'dist/new.txt').read_text(),'new live child')
            # When a real file comes back, it replaces the generated fallback.
            (source/'dist/installer/CMakeLists.txt').write_text('returned local file')
            V.source_view(source,base/'generated')
            self.assertEqual((view/'dist/installer/CMakeLists.txt').read_text(),'returned local file')
            self.assertEqual((view/'dist/installer/CMakeLists.txt').resolve(), (source/'dist/installer/CMakeLists.txt').resolve())

    def test_clean_source_and_separate_destination(self):
        with tempfile.TemporaryDirectory(prefix='source-view-test-',dir=ROOT/'build') as folder:
            base=Path(folder);source=repository(base/'source')
            (source/'file').write_text('source');commit(source)
            self.assertEqual(V.source_view(source,base/'view'),source.resolve())
            with self.assertRaises(ValueError):V.source_view(source,source/'build')
            (base/'alias').symlink_to(source, target_is_directory=True)
            with self.assertRaises(ValueError):V.source_view(source,base/'alias/build')

    def test_missing_staged_addition_is_not_replaced(self):
        with tempfile.TemporaryDirectory(prefix='source-view-test-',dir=ROOT/'build') as folder:
            base=Path(folder);source=repository(base/'source')
            (source/'original').write_text('original');commit(source)
            (source/'new').write_text('user work');git(source,'add','new');(source/'new').unlink()
            before=git(source,'diff','--cached','--binary')
            with self.assertRaises(ValueError):V.source_view(source,base/'generated')
            self.assertEqual(git(source,'diff','--cached','--binary'),before)
            self.assertFalse((source/'new').exists())

if __name__=='__main__':unittest.main()
