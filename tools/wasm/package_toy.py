"""Stage a relative-path Toy site; keep the uncompressed Wasm in the build tree."""
import argparse
import gzip
import base64
import hashlib
import json
import re
from pathlib import Path
import posixpath
import shutil
import subprocess
import runpy
import zipfile
import struct

ROOT = Path(__file__).resolve().parents[2]


def memory64_runtime(path):
    data = path.read_bytes()
    if data[:8] != b'\0asm\1\0\0\0':
        raise ValueError(f'Invalid Wasm module: {path}')
    cursor = 8

    def uleb():
        nonlocal cursor
        value = shift = 0
        while True:
            byte = data[cursor]
            cursor += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value
            shift += 7

    while cursor < len(data):
        section = data[cursor]
        cursor += 1
        size = uleb()
        end = cursor + size
        if section == 5:
            if uleb() != 1:
                raise ValueError(f'Expected one game linear memory: {path}')
            return bool(uleb() & 4)
        cursor = end
    raise ValueError(f'No defined game linear memory: {path}')


def copy_runtime_javascript(source, destination, memory64):
    if not memory64:
        shutil.copyfile(source, destination)
        return
    text = source.read_text(encoding='utf-8')
    # Emscripten's Memory64 beforeunload callback returns a BigInt pointer,
    # but UTF8ToString indexes the JS heap with Numbers. This cold browser
    # callback lacks the conversion emitted for ordinary imported pointers.
    # Do not wrap UTF8ToString globally or add work to per-frame API calls.
    old = 'if(confirmationMessage)confirmationMessage=UTF8ToString(confirmationMessage);'
    fixed = 'if(confirmationMessage)confirmationMessage=UTF8ToString(Number(confirmationMessage));'
    if text.count(old) == 1:
        text = text.replace(old, fixed, 1)
    elif text.count(fixed) != 1:
        raise ValueError('Review Memory64 beforeunload pointer handling after Emscripten changes')
    destination.write_text(text, encoding='utf-8')


def fingerprint_toy_assets(output, files):
    """Rewrite local references before hashing so Web Workers and worklets also resolve."""
    available = set(files)
    mapped = {}
    active = set()
    relative_file = re.compile(r'''(["'])(\.\.?/[a-zA-Z0-9_./-]+)\1''')

    def rewrite(name):
        if name in mapped:
            return mapped[name]
        if name in active:
            raise ValueError(f'Circular Toy asset reference: {name}')
        active.add(name)
        source = output / name
        path = Path(name)
        if path.suffix in {'.js', '.css', '.html'}:
            folder = posixpath.dirname(name)

            def replace(match):
                quote, reference = match.groups()
                # Imports resolve relative to the module. Some browser APIs
                # (including AudioWorklet.addModule) resolve from index.html.
                path = posixpath.normpath(posixpath.join(folder, reference))
                if path not in available:
                    path = posixpath.normpath(reference)
                if path not in available:
                    return match[0]
                target = posixpath.basename(rewrite(path))
                return quote + reference[:reference.rfind('/') + 1] + target + quote

            source.write_text(relative_file.sub(replace, source.read_text(encoding='utf-8')),
                              encoding='utf-8', newline='\n')
        elif name in {'start-local.cmd', 'start-local.sh'}:
            server_name = rewrite('serve.py')
            source.write_text(source.read_text(encoding='utf-8').replace('serve.py', server_name),
                              encoding='utf-8', newline='\r\n' if name.endswith('.cmd') else '\n')
        elif name == 'README.txt':
            documentation = source.read_text(encoding='utf-8')
            for target in ('start-local.cmd', 'start-local.sh', 'web-config.js', 'save-bundle.json',
                           'save-editor-manifest.json'):
                documentation = documentation.replace(target, rewrite(target))
            documentation = documentation.replace('web-build-manifest.json', 'web-build-manifest.*.json')
            source.write_text(documentation, encoding='utf-8', newline='\n')
        active.remove(name)
        if name == 'index.html':
            mapped[name] = name
        else:
            checksum = hashlib.sha256()
            with source.open('rb') as stream:
                for chunk in iter(lambda: stream.read(1024 * 1024), b''):
                    checksum.update(chunk)
            digest = checksum.hexdigest()[:16]
            suffix = '.wasm.gz' if name.endswith('.wasm.gz') else path.suffix
            stem = path.name[:-len(suffix)] if suffix else path.name
            final_name = path.with_name(f'{stem}.{digest}{suffix}').as_posix()
            source.replace(output / final_name)
            mapped[name] = final_name
        return mapped[name]

    for name in files:
        rewrite(name)
    index = output / 'index.html'
    asset_names = {name: mapped[name] for name in files
                   if name == 'pvz-perf.data' or (name.startswith('pvz-perf') and name.endswith(('.js', '.wasm.gz')))}
    markup = index.read_text(encoding='utf-8')
    entry = '<body>'
    if markup.count(entry) != 1:
        raise ValueError('Toy index must have exactly one <body> tag')
    asset_script = '<script>window.PVZAssetNames=' + json.dumps(asset_names, separators=(',', ':')) + ';</script>'
    index.write_text(markup.replace(entry, entry + '\n' + asset_script, 1),
                     encoding='utf-8', newline='\n')
    return [mapped[name] for name in files]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--build', type=Path, default=ROOT / 'out/wasm/game/site')
    parser.add_argument('--output', type=Path, default=ROOT / 'out/wasm/toy')
    parser.add_argument('--config', type=Path, default=ROOT / 'tools/wasm/game/web-config.json')
    parser.add_argument('--save-bundle', type=Path, help='Matching completed-profile/endless ZIP; defaults to the current native version')
    parser.add_argument('--version', help='Explicit preview version; defaults to the native product version')
    parser.add_argument('--bilibili', action='store_true', help='Disable API bypass and fingerprint assets for Toy caching')
    parser.add_argument('--diagnostics', action='store_true', help='Separate diagnostic distribution with recording enabled by default')
    parser.add_argument('--memory64', action='store_true', help='Require native Wasm Memory64 (diagnostic package, no wasm32 fallback)')
    parser.add_argument('--webgpu', action='store_true', help='Package WebGPU; optionally add selectable WebGL through --webgl-build')
    parser.add_argument('--omit-wasm32-webgpu', action='store_true', help='Ship wasm64 WebGPU/WebGL plus scalar wasm32 WebGL only')
    parser.add_argument('--webgl-build', type=Path, help='Include selectable WebGL runtime, sharing the same data package')
    parser.add_argument('--wasm64-build', type=Path, help='Add optional Memory64 primary runtime; Memory64-capable browsers prefer wasm64')
    parser.add_argument('--wasm64-webgl-build', type=Path, help='Memory64 WebGL runtime paired with --webgl-build')
    args = parser.parse_args()
    version_source = (ROOT / 'pvzPerf/LawnApp.cpp').read_text(encoding='utf-8')
    native_version = re.search(r'mProductVersion\s*=\s*"([^"]+)"', version_source).group(1)
    version = args.version or native_version
    config = json.loads(args.config.read_text(encoding='utf-8'))
    if not isinstance(config.get('bypassBilibiliChecks'), bool):
        raise ValueError('bypassBilibiliChecks must be a boolean')
    if not isinstance(config.get('rewardVideoBvid'), str) or not re.fullmatch(r'BV[0-9A-Za-z]{10}',config['rewardVideoBvid']):
        raise ValueError('rewardVideoBvid must be one BV string')
    if args.bilibili:
        config['bypassBilibiliChecks'] = False
    config['diagnosticsDefault'] = args.diagnostics
    required = ['pvz-perf.js', 'pvz-perf.wasm', 'pvz-perf.data']
    for name in required:
        if not (args.build / name).is_file():
            raise FileNotFoundError(args.build / name)
    if args.memory64 and (args.wasm64_build or args.wasm64_webgl_build):
        parser.error('--memory64 is a standalone diagnostic mode; do not combine with optional runtimes')
    if args.webgl_build and not args.webgpu:
        parser.error('--webgl-build requires --webgpu')
    if bool(args.wasm64_webgl_build) != bool(args.wasm64_build and args.webgl_build):
        parser.error('Dual-backend Memory64 needs both --wasm64-build and --wasm64-webgl-build')
    if args.omit_wasm32_webgpu and (args.memory64 or not args.webgpu or not args.webgl_build or not args.wasm64_build or not args.wasm64_webgl_build):
        parser.error('--omit-wasm32-webgpu requires all three alternative runtimes and a wasm32 primary build')
    builds = [] if args.omit_wasm32_webgpu else [(args.build, args.memory64)]
    if args.webgl_build: builds.append((args.webgl_build, args.memory64))
    if args.wasm64_build: builds.append((args.wasm64_build, True))
    if args.wasm64_webgl_build: builds.append((args.wasm64_webgl_build, True))
    resource_build = args.webgl_build if args.omit_wasm32_webgpu else args.build
    resource_hash = hashlib.sha256((resource_build / 'pvz-perf.data').read_bytes()).digest()
    for build, is64 in builds:
        for name in required:
            if not (build / name).is_file(): raise FileNotFoundError(build / name)
        if memory64_runtime(build / 'pvz-perf.wasm') != is64:
            raise ValueError(f'Unexpected Wasm memory model: {build}')
        if hashlib.sha256((build / 'pvz-perf.data').read_bytes()).digest() != resource_hash:
            raise ValueError(f'All runtimes must share the identical resource package: {build}')
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "save-tool.html").unlink(missing_ok=True)
    (args.output / "save-tool-runtime.js").unlink(missing_ok=True)
    (args.output / "save-initial-records-v4.json.gz").unlink(missing_ok=True)
    support_files = ['index.html', 'launcher.js', 'launcher.css', 'startup.js', 'diagnostics.js', 'rewards.js', 'lineups.js', 'lineup-storage.js', 'frame-rate.js', 'graphics.js', 'runtime-selection.js', 'save-tools.js', 'save-maintenance.js', 'save-editor-host.js', 'progress-storage.js', 'shared-storage.js', 'local-save-storage.js', 'text-input.js', 'serve.py',
                     'start-local.cmd', 'start-local.sh', 'README.txt']
    for name in support_files:
        shutil.copyfile(ROOT / 'tools/wasm/game' / name, args.output / name)
    # The HTML tool is built and maintained in PvzDevTools; ship its artifact.
    editor_text = (ROOT / 'tools/bin/web/save-editor.html').read_bytes().decode('utf-8')
    (args.output / 'save-editor-document.js').write_text(
        'export default ' + json.dumps(editor_text, ensure_ascii=False) + ';\n', encoding='utf-8')
    (args.output / 'save-editor.html').unlink(missing_ok=True)
    shutil.copyfile(ROOT / 'tools/bin/web/manifest.json', args.output / 'save-editor-manifest.json')
    shutil.copyfile(ROOT / 'tools/bin/web/save-codec.js', args.output / 'save-codec.js')
    shutil.copyfile(ROOT / 'tools/bin/web/lineup-library.js', args.output / 'lineup-library.js')
    for name in ['save-tool-core.js', 'save-tool-worker.js', 'save-tool-client.js', 'save-model.js', 'save-prefab.js', 'save-generate.js', 'save-lineups.js']:
        shutil.copyfile(ROOT / 'tools/bin/web' / name, args.output / name)
        support_files.append(name)
    support_files += ['save-editor-document.js', 'save-editor-manifest.json', 'save-codec.js', 'lineup-library.js']
    readme = args.output / 'README.txt'
    text = readme.read_text(encoding='utf-8')
    readme.write_text('pvz_perf Web v' + version + '\n' + text.split('\n', 1)[1], encoding='utf-8')
    (args.output / 'web-config.js').write_text('window.PVZWebConfig = ' + json.dumps(config, ensure_ascii=False, indent=2) + ';\n', encoding='utf-8')
    shutil.copyfile(resource_build / 'pvz-perf.data', args.output / 'pvz-perf.data')
    files = support_files + ['web-config.js', 'pvz-perf.data']
    if not args.omit_wasm32_webgpu:
        copy_runtime_javascript(args.build / 'pvz-perf.js', args.output / 'pvz-perf.js', args.memory64)
        (args.output / 'pvz-perf.wasm.gz').write_bytes(gzip.compress((args.build / 'pvz-perf.wasm').read_bytes(), compresslevel=9, mtime=0))
        files += ['pvz-perf.js', 'pvz-perf.wasm.gz']
    else:
        for name in ('pvz-perf.js', 'pvz-perf.wasm.gz'):
            (args.output / name).unlink(missing_ok=True)
    if args.webgl_build:
        if not args.webgpu:
            raise ValueError('--webgl-build requires --webgpu')
        if hashlib.sha256((args.webgl_build / 'pvz-perf.data').read_bytes()).digest() != resource_hash:
            raise ValueError('WebGL and WebGPU must use the same resource package')
        copy_runtime_javascript(args.webgl_build / 'pvz-perf.js', args.output / 'pvz-perf-webgl.js', args.memory64)
        (args.output / 'pvz-perf-webgl.wasm.gz').write_bytes(gzip.compress((args.webgl_build / 'pvz-perf.wasm').read_bytes(), compresslevel=9, mtime=0))
        files += ['pvz-perf-webgl.js', 'pvz-perf-webgl.wasm.gz']
    for build, stem in [(args.wasm64_build, 'pvz-perf-wasm64'), (args.wasm64_webgl_build, 'pvz-perf-webgl-wasm64')]:
        if not build: continue
        copy_runtime_javascript(build / 'pvz-perf.js', args.output / (stem + '.js'), True)
        (args.output / (stem + '.wasm.gz')).write_bytes(gzip.compress((build / 'pvz-perf.wasm').read_bytes(), compresslevel=9, mtime=0))
        files += [stem + '.js', stem + '.wasm.gz']
    graphics = {'version': version, 'webgpu': args.webgpu, 'fallback': bool(args.webgl_build),
                'memory64': args.memory64, 'memory64Available': bool(args.wasm64_build), 'simd128': True,
                'webgpuMemory64Only': args.omit_wasm32_webgpu}
    (args.output / 'graphics-config.js').write_text('window.PVZGraphicsConfig = ' + json.dumps(graphics) + ';\n', encoding='utf-8')
    files.append('graphics-config.js')
    license_path = args.output / 'licenses/stb-vorbis.txt'
    license_path.parent.mkdir(exist_ok=True)
    shutil.copyfile(ROOT / 'tools/wasm/licenses/stb-vorbis.txt', license_path)
    files.append('licenses/stb-vorbis.txt')
    if args.webgpu:
        license_path = args.output / 'licenses/emdawnwebgpu.txt'
        license_path.parent.mkdir(exist_ok=True)
        shutil.copyfile(ROOT / 'tools/wasm/licenses/emdawnwebgpu.txt', license_path)
        files.append('licenses/emdawnwebgpu.txt')
    decoder = ROOT / 'out/dependencies/libopenmpt-web-0.8.10'
    runtime = decoder / 'bin/wasm/libopenmpt.js'
    if not runtime.is_file():
        raise FileNotFoundError('Install official libopenmpt 0.8.10 Web bundle at ' + str(decoder))
    audio = args.output / 'audio'
    audio.mkdir(exist_ok=True)
    for name in ['openmpt-runtime.mjs', 'music-engine.mjs', 'music-mixer.mjs', 'music-worklet.mjs']:
        (audio / name).unlink(missing_ok=True)
    (audio / 'openmpt-runtime.js').write_text(
        'export function createOpenMpt(libopenmpt){\n' + runtime.read_text() +
        '\nif(libopenmpt.randomFill)randomFill=libopenmpt.randomFill;Module.heap=()=>HEAPU8;Module.functionAt=index=>wasmTable.get(index);return Module;\n}\n', encoding='utf-8')
    shutil.copyfile(decoder / 'bin/wasm/libopenmpt.wasm', audio / 'libopenmpt.wasm')
    files += ['audio/openmpt-runtime.js', 'audio/libopenmpt.wasm']
    for source in (ROOT / 'tools/wasm/game/audio').glob('*.js'):
        shutil.copyfile(source, audio / source.name)
        files.append('audio/' + source.name)
    for source in [decoder / 'license.txt', *(decoder / 'licenses').glob('*')]:
        destination = audio / 'licenses' / source.name
        destination.parent.mkdir(exist_ok=True)
        shutil.copyfile(source, destination)
        files.append('audio/licenses/' + source.name)
    baseline = args.save_bundle or (ROOT / f'out/distribution/v{native_version}/perfect-save-and-endless-v{native_version}.zip')
    if not baseline.is_file():
        raise FileNotFoundError(f'Build matching save bundle first: {baseline}')
    with zipfile.ZipFile(baseline) as source:
        checkpoint=source.read('data/game1_58.dat64')
        schema_source=(ROOT/'pvzPerf/Lawn/System/LevelSaveFormat.h').read_text(encoding='utf-8')
        def schema_constant(name):
            return int(re.search(r'\b'+name+r'\s*=\s*(0x[0-9a-fA-F]+|[0-9]+)',schema_source).group(1),0)
        expected=(schema_constant('DAT64_VERSION'),schema_constant('DAT64_SCHEMA_ID'),schema_constant('DAT64_MINOR_VERSION'))
        actual=(struct.unpack_from('<I',checkpoint,8)[0],*struct.unpack_from('<II',checkpoint,36))
        if checkpoint[:8]!=b'PVZDAT64' or actual!=expected:
            raise ValueError(f'Preset save format differs from game: {actual}, expected {expected}')
        for name in ['users.dat', 'user1.dat64', 'game1_58.dat64']:
            relative = 'development-save/' + name
            destination = args.output / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            # Regenerate the completed profile: older release ZIPs omitted First Aid.
            data = (runpy.run_path(str(ROOT / 'tools/package-test-saves.py'))['completed_profile']()
                    if name == 'user1.dat64' else source.read('data/' + name))
            destination.write_bytes(data)
            files.append(relative)
    bundle = {name: base64.b64encode((args.output / 'development-save' / name).read_bytes()).decode('ascii') for name in ['users.dat','user1.dat64','game1_58.dat64']}
    (args.output / 'save-bundle.json').write_text(json.dumps(bundle,separators=(',',':')),encoding='utf-8')
    files = [name for name in files if not name.startswith('development-save/')] + ['save-bundle.json']
    if args.bilibili:
        files = fingerprint_toy_assets(args.output, files)
    source_commit = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    manifest = {
        'version': version,
        'backend': 'WebGPU' if args.webgpu else 'WebGL2',
        'webgl_fallback': bool(args.webgl_build),
        'memory_model': 'wasm64' if args.memory64 else 'wasm32',
        'memory_models': ['wasm32', 'wasm64'] if args.wasm64_build else ['wasm64' if args.memory64 else 'wasm32'],
        'source_commit': source_commit,
        'source_dirty': bool(subprocess.check_output(
            ['git', 'status', '--porcelain', '--', 'tools/wasm', 'pvzPerf', 'CMake'], cwd=ROOT, text=True).strip()),
        'source_url': 'https://github.com/YuHao2006/pvz_perf/tree/' + source_commit,
        'bypass_bilibili_checks': config['bypassBilibiliChecks'],
        'files': {name: {'bytes': (args.output / name).stat().st_size,
                         'sha256': hashlib.sha256((args.output / name).read_bytes()).hexdigest()}
                  for name in files},
    }
    manifest_text = json.dumps(manifest, ensure_ascii=False, indent=2) + '\n'
    manifest_name = 'web-build-manifest.json'
    if args.bilibili:
        digest = hashlib.sha256(manifest_text.encode('utf-8')).hexdigest()[:16]
        manifest_name = f'web-build-manifest.{digest}.json'
    (args.output / manifest_name).write_text(manifest_text, encoding='utf-8', newline='\n')
    files.append(manifest_name)
    sizes = {name: (args.output / name).stat().st_size for name in files}
    archive_path = args.output.parent / ('pvz-perf-toy-bilibili.zip' if args.bilibili else 'pvz-perf-toy.zip')
    with zipfile.ZipFile(archive_path, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name in files:
            archive.write(args.output / name, name)
    print(json.dumps({'files': sizes, 'total_bytes': sum(sizes.values()),
                      'zip_bytes': archive_path.stat().st_size}, indent=2))


if __name__ == '__main__':
    main()
