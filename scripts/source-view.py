#!/usr/bin/env python3
"""Supply missing pinned Git files in a generated view; never repair vendor working trees."""
from pathlib import Path
import json, os, shutil, subprocess, tempfile


def git(root, *args):
    return subprocess.check_output(['git', '-C', str(root), *args])


def repositories(root):
    yield root
    modules = root / '.gitmodules'
    if not modules.is_file():
        return
    result = subprocess.run(['git', 'config', '-z', '-f', str(modules), '--get-regexp', r'^submodule\..*\.path$'], stdout=subprocess.PIPE)
    if result.returncode not in (0, 1):
        raise RuntimeError(f'Cannot read submodules in {root}')
    for record in result.stdout.split(b'\0'):
        if not record:
            continue
        child = root / os.fsdecode(record.split(b'\n', 1)[1])
        if not child.resolve().is_relative_to(root.resolve()):
            raise ValueError('Submodule path escapes its source checkout')
        if (child / '.git').exists():
            yield from repositories(child)


def source_view(source, destination):
    source, destination = Path(source).resolve(), Path(destination).absolute()
    resolved_destination = destination.resolve()
    if resolved_destination.is_relative_to(source) or source.is_relative_to(resolved_destination):
        raise ValueError('Generated view must be separate from the source checkout')
    missing = []
    for repo in repositories(source):
        deleted = [p for p in git(repo, 'ls-files', '--deleted', '-z').split(b'\0') if p]
        if not deleted:
            continue
        entries = git(repo, 'ls-tree', '-r', '-z', 'HEAD', '--', *map(os.fsdecode, deleted))
        found = set()
        for record in entries.split(b'\0'):
            if not record:
                continue
            header, name = record.split(b'\t', 1)
            mode, kind, oid = header.decode().split()
            if kind != 'blob' or mode not in ('100644', '100755', '120000'):
                raise ValueError(f'Unsupported pinned source entry: {name!r}')
            found.add(name)
            relative = (repo.relative_to(source) / os.fsdecode(name)).as_posix()
            missing.append((relative, mode, oid, str(repo)))
        if found != set(deleted):
            raise ValueError('A missing indexed file is not in HEAD; preserve and resolve staged source edits first')
    if not missing:
        return source
    missing.sort()
    parents = {Path('.')}
    for name, *_ in missing:
        parents.update(Path(name).parents)
    # Existing directories remain live symlinks unless an overlay is necessary.
    # Refresh containers when a new source child appears, or a missing file returns.
    contents = [(str(p), sorted(c.name for c in (source/p).iterdir()) if (source/p).is_dir() else []) for p in sorted(parents)]
    state = {'source': str(source), 'commit': git(source, 'rev-parse', 'HEAD').decode().strip(),
             'missing': missing, 'contents': contents}
    manifest = destination.with_name(destination.name + '.json')
    try:
        cached = json.loads(manifest.read_text())
    except (OSError, ValueError):
        cached = None
    if destination.is_dir() and cached == json.loads(json.dumps(state)):
        return destination
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = Path(tempfile.mkdtemp(prefix=destination.name + '-', dir=destination.parent))
    try:
        for child in source.iterdir():
            if child.name != '.git':
                (temporary / child.name).symlink_to(child, target_is_directory=child.is_dir())
        for name, mode, oid, repo in missing:
            parent = temporary
            for part in Path(name).parts[:-1]:
                parent = parent / part
                if parent.is_symlink():
                    original = parent.resolve()
                    parent.unlink()
                    parent.mkdir()
                    if original.is_dir():
                        for child in original.iterdir():
                            (parent / child.name).symlink_to(child, target_is_directory=child.is_dir())
                else:
                    parent.mkdir(exist_ok=True)
            target = temporary / name
            if target.is_symlink():
                target.unlink()
            data = git(Path(repo), 'cat-file', 'blob', oid)
            if mode == '120000':
                target.symlink_to(os.fsdecode(data))
            else:
                target.write_bytes(data)
                target.chmod(0o755 if mode == '100755' else 0o644)
        # Only app-owned generated output is replaced. Symlinks are never followed.
        if destination.is_symlink():
            destination.unlink()
        elif destination.exists():
            shutil.rmtree(destination)
        temporary.rename(destination)
        manifest.write_text(json.dumps(state, indent=2) + '\n')
    finally:
        if temporary.exists():
            shutil.rmtree(temporary)
    print(f'{source.name}: supplied {len(missing)} missing pinned files in {destination}', flush=True)
    return destination
