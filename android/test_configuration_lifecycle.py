"""Execute Activity callback bodies with platform-boundary doubles, never a device claim."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent
_JAVA_HOME = os.environ.get("BRUM_JAVA_HOME") or os.environ.get("JAVA_HOME")
if _JAVA_HOME:
    JAVA = Path(_JAVA_HOME) / "bin"
elif os.name == "nt":
    JAVA = Path("C:/Program Files/Android/Android Studio/jbr/bin")
else:
    JAVA = None
BASE = ROOT / "app/src/main/java/com/brumclassics/mobile"


def _java_tool(name):
    suffix = ".exe" if os.name == "nt" else ""
    if JAVA is not None:
        candidate = JAVA / f"{name}{suffix}"
        if candidate.exists():
            return str(candidate)
    resolved = shutil.which(name)
    if resolved:
        return resolved
    return str((JAVA or Path()) / f"{name}{suffix}")


def callback(path):
    source = path.read_text(encoding="utf-8")
    signature = "public void onConfigurationChanged(Configuration newConfig) {"
    if signature not in source:
        return "super.onConfigurationChanged(newConfig);"  # Baseline inherits this behavior.
    start = source.index(signature) + len(signature)
    depth, index = 1, start
    while depth:
        depth += (source[index] == "{") - (source[index] == "}")
        index += 1
    return source[start:index-1].replace("android.R.id.content", "1")


class ConfigurationLifecycleTests(unittest.TestCase):
    def test_configuration_reflows_without_restarting_live_sessions(self):
        methods = [callback(BASE / name) for name in ["MainActivity.java", "emulation/IntegratedEmulatorActivity.java", "murb/MurbRemoteGamepadActivity.java"]]
        source = r"""
class Configuration {}
class View { int cancels, insets; void requestApplyInsets() { ++insets; } }
class ConfigurationLayout {
 int reflows;
 static void cancelTouches(View v) { ++v.cancels; }
 void reflow(View v) { ++reflows; }
}
class Live {
 int refresh, stops, starts;
 void onHostConfigurationChanged() { ++refresh; }
 void onDisplayConfigurationChanged() { ++refresh; }
 void refreshConfiguration() { ++refresh; }
 void cancelGesture() { ++refresh; }
 void pauseEmulation() { ++stops; }
 void resumeEmulation() { ++starts; }
 void destroy() { ++stops; }
 void disconnect() { ++stops; }
}
class Base {
 final View root = new View();
 ConfigurationLayout configurationLayout = new ConfigurationLayout();
 final Live emulatorView = new Live(), canvasView = new Live(), achievementOverlay = new Live();
 final Live dpadView = new Live(), analogView = new Live(), rightAnalogView = new Live(), client = new Live();
 final Object pairing = new Object();
 int recreations;
 View findViewById(int id) { return root; }
 void onConfigurationChanged(Configuration config) {}
 void hideSystemUI() {}
 void recreate() { ++recreations; }
 void startClient() { ++client.starts; }
}
class MainHandler extends Base { public void onConfigurationChanged(Configuration newConfig) { MAIN } }
class IntegratedHandler extends Base { public void onConfigurationChanged(Configuration newConfig) { INTEGRATED } }
class RemoteHandler extends Base { public void onConfigurationChanged(Configuration newConfig) { REMOTE } }
public class ConfigurationLifecycleProbe {
 public static void main(String[] args) {
  for (Base activity : new Base[] {new MainHandler(), new IntegratedHandler(), new RemoteHandler()}) {
   Object pairing = activity.pairing;
   Live runtime = activity.emulatorView, connection = activity.client;
   for (int i = 0; i < 50; i++) activity.onConfigurationChanged(new Configuration());
   if (activity.configurationLayout.reflows != 50 || activity.root.cancels != 50)
    throw new AssertionError(activity.getClass() + " left existing pixel layout/gestures stale");
   if (activity.achievementOverlay.refresh != 50) throw new AssertionError("overlay not reflowed");
   if (activity.recreations != 0 || runtime.stops != 0 || runtime.starts != 0 || connection.stops != 0 || connection.starts != 0)
    throw new AssertionError("configuration restarted runtime or websocket");
   if (activity.pairing != pairing || activity.emulatorView != runtime || activity.client != connection)
    throw new AssertionError("session identity replaced");
   if (activity instanceof IntegratedHandler && (runtime.refresh != 50 || activity.dpadView.refresh != 50 || activity.analogView.refresh != 50 || activity.rightAnalogView.refresh != 50))
    throw new AssertionError("integrated input geometry not released");
   if (activity instanceof RemoteHandler && activity.canvasView.refresh != 50) throw new AssertionError("remote zones not rebuilt");
  }
  System.out.println("3 actual callbacks x50 configuration events: reflow/cancel PASS; runtime/websocket untouched");
 }
}
"""
        for marker, body in zip(["MAIN", "INTEGRATED", "REMOTE"], methods):
            source = source.replace(marker, body)
        with tempfile.TemporaryDirectory(prefix="brum-config-") as tmp:
            directory = Path(tmp)
            path = directory / "ConfigurationLifecycleProbe.java"
            path.write_text(source, encoding="utf-8")
            result = subprocess.run([_java_tool("javac"), "-Xlint:all", "-Werror", "-d", str(directory), str(path)], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            result = subprocess.run([_java_tool("java"), "-cp", str(directory), "ConfigurationLifecycleProbe"], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            print(result.stdout, end="")

    def test_qr_modes_and_no_demo_placeholders(self):
        qr_source = (BASE / "ui/QrScannerActivity.java").read_text(encoding="utf-8")
        for expected in ['"global"', '"pair"', '"mybrum"', '"murb"', 'EXTRA_MANUAL_REQUESTED', 'ALSO_INVERTED', 'GlobalHistogramBinarizer']:
            self.assertIn(expected, qr_source)

        repo_source = (BASE / "data/GameRepository.java").read_text(encoding="utf-8")
        self.assertIn("Collections.emptyList()", repo_source)
        for forbidden in ["Neon Circuit", "Echoes of Atlas", "Iron Frontier", "Moonlit Vale", "MODO DEMONSTRA"]:
            self.assertNotIn(forbidden, repo_source)

        main_source = (BASE / "MainActivity.java").read_text(encoding="utf-8")
        for expected in ['else if ("mybrumcontrol".equals(currentScreen)) return;', 'boolean refreshMyBrumOnResume = false;']:
            self.assertIn(expected, main_source)
        for forbidden in ['"MODO DEMONSTRAÇÃO"', "Estes jogos são exemplos", "PERFIL OFFLINE / DEMONSTRATIVO", '"JOGADOR LOCAL"', "biblioteca demonstrativa"]:
            self.assertNotIn(forbidden, main_source)
        self.assertFalse((BASE / "sync/LauncherSyncGateway.java").exists())

    def test_motion_polish_and_lifecycle_guards(self):
        for java_file in BASE.rglob("*.java"):
            src = java_file.read_text(encoding="utf-8")
            self.assertNotIn("import androidx.", src, f"AndroidX import forbidden in {java_file}")

        core_view = (BASE / "emulation/BrumCoreView.java").read_text(encoding="utf-8")
        self.assertIn("BitmapShader", core_view)
        self.assertIn("Shader.TileMode.REPEAT", core_view)
        draw_scan_idx = core_view.index("private void drawScanlineOrGrid")
        self.assertNotIn("drawLine(", core_view[draw_scan_idx:draw_scan_idx + 400])

        tucho = (BASE / "assistant/TuchoAssistant.java").read_text(encoding="utf-8")
        on_draw_idx = tucho.index("protected void onDraw(Canvas canvas)")
        self.assertNotIn("decodeResource", tucho[on_draw_idx:])

        main_source = (BASE / "MainActivity.java").read_text(encoding="utf-8")
        self.assertIn("syncClassicsIfDueRunnable", main_source)
        self.assertIn('if (!"companion".equals(currentScreen)', main_source)

        remote_source = (BASE / "murb/MurbRemoteGamepadActivity.java").read_text(encoding="utf-8")
        self.assertIn("uiHandler.removeCallbacks(reconnectRunnable)", remote_source)

        qr_source = (BASE / "ui/QrScannerActivity.java").read_text(encoding="utf-8")
        self.assertIn("pauseAnimations()", qr_source)

if __name__ == "__main__": unittest.main()
