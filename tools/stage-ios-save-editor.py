"""Build a self-contained copy of the shared save editor for native launchers."""

from pathlib import Path
import re
import runpy
import subprocess
import sys
import tempfile


def stage(root, destination):
    with tempfile.TemporaryDirectory() as temporary:
        working = Path(temporary)
        runpy.run_path(str(root / "tools/stage-android-save-editor.py"))["stage"](root, working)
        executor = root / "harmonyos/entry/src/main/resources/rawfile/save-editor/save-tool-executor.js"
        (working / "save-tool-executor.js").write_bytes(executor.read_bytes())
        (working / "save-tool-client.js").write_text(
            """import {execute} from './save-tool-executor.js';
export function runIndependentSaveTool(request, bytes, profile) {
    return execute({name: 'game1_' + (request.mode ?? 58) + '.dat64', request, bytes, profile});
}
""", encoding="utf8")
        adapter = working / "android-save-host.js"
        source = adapter.read_text(encoding="utf8").replace(
            "PvzAndroid.command(op, name, data, offset, first)",
            "prompt('pvz-save', JSON.stringify({op, name, data, offset, first}))",
        )
        adapter.write_text(source, encoding="utf8")
        html = (working / "save-editor.html").read_text(encoding="utf8")
        inline_script, = re.findall(r"<script>(.*?)</script>", html, flags=re.S)
        script = inline_script
        script = script.replace(
            "window.postMessage({channel,op:'init',payload:await standalone.initial()},origin)",
            "window.dispatchEvent(new MessageEvent('message',{source:window,origin,"
            "data:{channel,op:'init',payload:await standalone.initial()}}))",
        )
        (working / "editor.js").write_text(script, encoding="utf8")
        command = "npx.cmd" if sys.platform == "win32" else "npx"
        subprocess.run([command, "--yes", "esbuild@0.25.12", "editor.js", "--bundle",
                        "--format=iife", "--target=safari18", "--outfile=editor-bundle.js"],
                       cwd=working, check=True)
        bundle = (working / "editor-bundle.js").read_text(encoding="utf8")
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_text(html.replace("<script>" + inline_script + "</script>",
            "<script>" + bundle.replace("</script", "<\\/script") + "</script>", 1),
            encoding="utf8", newline="\n")


if __name__ == "__main__":
    stage(Path(__file__).resolve().parents[1], Path(sys.argv[1]))
