"""Run the actual host scheduling statements as portable C++, without Apple APIs.

This checks timing/PCM budgets, not device playback or PPSSPP execution.
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parent.parent
ENGINE = ROOT / "ios/BRUMCLASSICSMobile/Libretro/BrumLibretroEngine.mm"


class LibretroHostTimingTests(unittest.TestCase):
    def test_hardware_scheduler_preserves_frame_and_pcm_budget(self):
        engine = ENGINE.read_text(encoding="utf-8")
        run_frame = engine.split("- (void)runFrame {", 1)[1]
        schedule = run_frame.split("NSUInteger frameCount =", 1)[1].split(
            "if (frameCount == 0)", 1
        )[0]
        cadence = (ROOT / "shared/brum-core/FrameCadence.hpp").as_posix()
        source = r'''
#include <cmath>
#include <cstddef>
#include <cstdio>
#include "CADENCE_HEADER"
using NSUInteger = std::size_t;
static NSUInteger scheduled(brum::FrameCadence &_frameCadence, double now,
                           bool _hardwareInitialized, bool _fastForwardEnabled,
                           bool _preservePspFrameBudget = true) {
    (void)_hardwareInitialized;
    const auto CACurrentMediaTime = [now] { return now; };
    NSUInteger frameCount = SCHEDULE
    return frameCount;
}
int main() {
    int failed = 0;
    for (const double refresh : {30.0, 60.0, 120.0}) {
        for (const bool jitter : {false, true}) {
            brum::FrameCadence cadence;
            cadence.setRate(60);
            unsigned long long frames = 0;
            double now = 0;
            for (unsigned tick = 0; tick <= static_cast<unsigned>(refresh * 10); ++tick) {
                frames += scheduled(cadence, now, true, false);
                // Alternating callbacks preserve wall time but exercise due=0/2/3.
                now += (jitter ? (tick % 2 ? 1.35 : 0.65) : 1.0) / refresh;
            }
            const auto pcmFrames = frames * 800; // 48 kHz stereo, 60 emulated fps.
            std::printf("%.0f Hz jitter=%d: %llu frames, %llu stereo PCM frames\n",
                        refresh, jitter, frames, pcmFrames);
            if (frames != 601 || pcmFrames != 480800) ++failed;
        }
    }
    brum::FrameCadence resume;
    resume.setRate(60);
    (void)scheduled(resume, 0, true, false);
    // Existing 100 ms bound must still prevent suspension catch-up storms.
    if (scheduled(resume, 100, true, false) != 6) ++failed;
    if (scheduled(resume, 101, true, true) != 5) ++failed;
    // This release changes PSP only; unrelated hardware backends keep their
    // previous one-frame scheduling behavior until separately validated.
    brum::FrameCadence other;
    other.setRate(60);
    (void)scheduled(other, 0, true, false, false);
    if (scheduled(other, 0.05, true, false, false) != 1) ++failed;
    return failed ? 1 : 0;
}
'''.replace("CADENCE_HEADER", cadence).replace("SCHEDULE", schedule)
        with tempfile.TemporaryDirectory(prefix="brum-host-timing-") as temporary:
            directory = Path(temporary)
            cpp = directory / "host_timing.cpp"
            executable = directory / ("host_timing.exe" if os.name == "nt" else "host_timing")
            cpp.write_text(source, encoding="utf-8")
            compiler = shutil.which("clang++") or shutil.which("g++")
            if compiler:
                command = [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror", str(cpp), "-o", str(executable)]
            elif os.name == "nt":
                vcvars = Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Microsoft Visual Studio/2022/Community/VC/Auxiliary/Build/vcvars64.bat"
                if not vcvars.is_file():
                    self.fail("C++ compiler unavailable; run with clang++, g++, or MSVC 2022")
                command = f'cmd /d /s /c ""{vcvars}" >nul && cl /nologo /std:c++17 /EHsc /W4 /WX "{cpp}" /Fe:"{executable}""'
            else:
                self.fail("C++ compiler unavailable")
            built = subprocess.run(command, cwd=directory, text=True, capture_output=True, check=False)
            self.assertEqual(built.returncode, 0, built.stdout + built.stderr)
            result = subprocess.run([str(executable)], text=True, capture_output=True, check=False)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            print(result.stdout, end="")


if __name__ == "__main__":
    unittest.main()
