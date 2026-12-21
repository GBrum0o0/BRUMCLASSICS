"""Execute host pause/cache decisions as C++ without claiming UIKit/EAGL execution."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile
import unittest

ENGINE = Path(__file__).parent / "BRUMCLASSICSMobile/Libretro/BrumLibretroEngine.mm"

class RotationLifecycleTests(unittest.TestCase):
    def test_quick_menu_does_not_probe_core_capabilities(self):
        body = ENGINE.read_text(encoding="utf-8").split("- (void)showBrumQuickMenu {", 1)[1]
        menu = body.split("- (void)showControlsAdjustmentMenu {", 1)[0]
        menu_code = re.sub(r"//[^\n]*|/\*[\s\S]*?\*/", "", menu)
        self.assertNotIn("self.capabilities", menu_code)
        self.assertNotRegex(menu_code, r"_core\.[A-Za-z_]+\(")

    def compile_and_run(self, source):
        with tempfile.TemporaryDirectory(prefix="brum-rotation-") as temporary:
            root = Path(temporary)
            cpp, exe = root / "test.cpp", root / "test.exe"
            cpp.write_text(source, encoding="utf-8")
            compiler = shutil.which("clang++") or shutil.which("g++")
            if compiler:
                command = [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror", str(cpp), "-o", str(exe)]
            else:
                vcvars = Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Microsoft Visual Studio/2022/Community/VC/Auxiliary/Build/vcvars64.bat"
                self.assertTrue(vcvars.is_file(), "C++ compiler unavailable")
                command = f'cmd /d /s /c ""{vcvars}" >nul && cl /nologo /std:c++17 /EHsc /W4 /WX "{cpp}" /Fe:"{exe}""'
            built = subprocess.run(command, cwd=root, text=True, capture_output=True)
            self.assertEqual(built.returncode, 0, built.stdout + built.stderr)
            result = subprocess.run([str(exe)], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_transition_and_menu_pause_cannot_override_other_pause_reasons(self):
        body = ENGINE.read_text(encoding="utf-8").split("- (void)updatePauseState {", 1)[1]
        expression = re.search(r"const BOOL shouldPause = (.*?);", body).group(1)
        self.compile_and_run(r"""
#include <cstdio>
int main() {
 int failures = 0;
 for (unsigned mask = 0; mask < 32; ++mask) {
  const bool _explicitlyPaused = mask & 1, _backgrounded = mask & 2, _audioInterrupted = mask & 4;
  [[maybe_unused]] const bool _menuPaused = mask & 8;
  [[maybe_unused]] const unsigned _orientationTransitionCount = (mask & 16) ? 1 : 0;
  const bool actual = EXPRESSION;
  if (actual != (mask != 0)) { std::printf("pause reasons lost: %u\n", mask); ++failures; }
 }
 return failures ? 1 : 0;
}
""".replace("EXPRESSION", expression))

    def test_fractional_drawable_allocations_are_reused_even_when_driver_rounds_differently(self):
        body = ENGINE.read_text(encoding="utf-8").split("- (BOOL)ensureHardwareDisplayDrawable {", 1)[1]
        start = body.index("    if (_hardwareDisplay")
        end = min(index for marker in ["    GLint prevReadFBO", "    EAGLContext *previousContext"]
                  if (index := body.find(marker, start)) >= 0)
        cache = body[start:end].replace("YES", "true").replace("NO", "false")
        self.compile_and_run(r"""
#include <cstdio>
struct Drawable {
 bool _hardwareDisplayReady = false, _hardwareDisplayAttempted = false;
 int _hardwareDisplayWidth = 0, _hardwareDisplayHeight = 0;
 int _hardwareDisplayRequestedWidth = 0, _hardwareDisplayRequestedHeight = 0;
 int allocations = 0;
 bool request(int expectedW, int expectedH, bool driverAccepts) {
CACHE
  ++allocations;
  _hardwareDisplayReady = driverAccepts;
  _hardwareDisplayWidth = expectedW;
  _hardwareDisplayHeight = expectedH + 1; // Real drivers may round differently.
  return driverAccepts;
 }
};
int main() {
 Drawable success;
 for (int frame = 0; frame < 600; ++frame) {
  if (!success.request(786, 445, true)) return 1;
 }
 if (success.allocations != 1) {
  std::puts("same geometry reallocates after 1px driver rounding"); return 2;
 }
 if (!success.request(445, 786, true) || success.allocations != 2) return 3;
 Drawable failure;
 for (int frame = 0; frame < 600; ++frame) {
  if (failure.request(786, 445, false)) return 4;
 }
 if (failure.allocations != 1) { std::puts("failed drawable retries every frame"); return 5; }
 // Foreground/rotation invalidates the attempt, permitting exactly one retry.
 failure._hardwareDisplayAttempted = false;
 if (!failure.request(786, 445, true) || failure.allocations != 2) return 6;
 std::puts("600-frame rounded/failure caches, resize and lifecycle retry PASS");
 return 0;
}
""".replace("CACHE", cache))

if __name__ == "__main__": unittest.main()
