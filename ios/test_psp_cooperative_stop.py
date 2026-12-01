"""Exercise the real exported stop-step implementation with a render-queue fixture.

Does not run PPSSPP or Apple graphics APIs; device/ObjC++ validation is separate.
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent


class CooperativeStopTests(unittest.TestCase):
    def stop_function(self):
        patch = (ROOT / "ios/patches/ppsspp-ios-libretro.patch").read_text(encoding="utf-8")
        function = patch.split('+extern "C" RETRO_API bool brum_retro_stop_step(void) {', 1)[1].split('+#endif', 1)[0]
        function = 'extern "C" bool brum_retro_stop_step(void) {' + "\n".join(
            line[1:] for line in function.splitlines() if line.startswith('+')
        )
        return function

    def test_stop_step_defers_join_and_thread_end_until_quiescent(self):
        source = r'''
#include <atomic>
#include <cassert>
#include <cstdio>
namespace Libretro {
enum class EmuThreadState { DISABLED, START_REQUESTED, RUNNING, PAUSED, QUIT_REQUESTED, STOPPED };
bool useEmuThread = true, emuPthreadValid = true;
std::atomic<EmuThreadState> emuThreadState(EmuThreadState::RUNNING);
int coreState = 0, emuPthread = 1, joins = 0;
constexpr int CORE_POWERDOWN = 9;
struct RenderQueue {
  int frames = 0, ends = 0;
  bool ThreadFrameTimed(int timeout) {
    assert(timeout == 1);
    assert(emuThreadState == EmuThreadState::QUIT_REQUESTED);
    if (++frames >= 2) emuThreadState = EmuThreadState::STOPPED;
    return frames < 2;
  }
  void ThreadEnd() { assert(emuThreadState == EmuThreadState::STOPPED || !emuPthreadValid); ++ends; }
} queue;
RenderQueue *ctx = &queue;
int pthread_join(int, void *) { assert(emuThreadState == EmuThreadState::STOPPED); ++joins; return 0; }
}
FUNCTION
int main() {
  using namespace Libretro;
  assert(!brum_retro_stop_step());
  assert(joins == 0 && queue.ends == 0 && coreState == CORE_POWERDOWN);
  assert(brum_retro_stop_step());
  assert(joins == 1 && queue.ends == 1 && !emuPthreadValid);
  assert(brum_retro_stop_step());
  assert(joins == 1 && queue.ends == 1);
  useEmuThread = false;
  assert(brum_retro_stop_step());
  assert(queue.frames == 2);
  std::puts("Cooperative stop: bounded render steps, quiescence, single join and ThreadEnd PASS");
}
'''.replace('FUNCTION', self.stop_function())
        self.run_fixture(source)

    def test_terminal_publication_between_host_reads_cannot_be_overwritten(self):
        # The worker publishes STOPPED immediately after the host reads RUNNING.
        # This deterministic atomic wrapper models that legal interleaving;
        # the exported function itself is extracted unchanged from the patch.
        source = r'''
#include <atomic>
#include <cassert>
#include <cstdio>
namespace Libretro {
enum class EmuThreadState { DISABLED, START_REQUESTED, RUNNING, PAUSED, QUIT_REQUESTED, STOPPED };
struct ScheduledState {
  std::atomic<EmuThreadState> value{EmuThreadState::RUNNING};
  unsigned reads = 0;
  EmuThreadState load() {
    const auto result = value.load();
    if (++reads == 2) value.store(EmuThreadState::STOPPED);
    return result;
  }
  operator EmuThreadState() { return load(); }
  void operator=(EmuThreadState state) { value.store(state); }
  bool compare_exchange_weak(EmuThreadState &expected, EmuThreadState desired) {
    return value.compare_exchange_weak(expected, desired);
  }
} emuThreadState;
bool useEmuThread = true, emuPthreadValid = true;
int coreState = 9, emuPthread = 1, joins = 0;
constexpr int CORE_POWERDOWN = 9;
struct RenderQueue {
  int ends = 0;
  bool ThreadFrameTimed(int timeout) { assert(timeout == 1); return false; }
  void ThreadEnd() { assert(emuThreadState.value.load() == EmuThreadState::STOPPED); ++ends; }
} queue;
RenderQueue *ctx = &queue;
int pthread_join(int, void *) { assert(emuThreadState.value.load() == EmuThreadState::STOPPED); ++joins; return 0; }
}
FUNCTION
int main() {
  using namespace Libretro;
  const bool completed = brum_retro_stop_step();
  std::printf("Terminal publication: completed=%d STOPPED=%d joins=%d\n", completed,
              emuThreadState.value.load() == EmuThreadState::STOPPED, joins);
  assert(completed && emuThreadState.value.load() == EmuThreadState::STOPPED);
  assert(joins == 1 && queue.ends == 1);
  assert(brum_retro_stop_step());
  assert(joins == 1 && queue.ends == 1);
}
'''.replace('FUNCTION', self.stop_function())
        self.run_fixture(source)

    def test_pending_quit_reasserts_powerdown_after_late_frame_reset(self):
        source = r'''
#include <atomic>
#include <cassert>
#include <cstdio>
namespace Libretro {
enum class EmuThreadState { DISABLED, START_REQUESTED, RUNNING, PAUSED, QUIT_REQUESTED, STOPPED };
bool useEmuThread = true, emuPthreadValid = true;
std::atomic<EmuThreadState> emuThreadState(EmuThreadState::QUIT_REQUESTED);
// EmuFrame may have entered just before QUIT and reset this to RUNNING.
int coreState = 0, emuPthread = 1, joins = 0;
constexpr int CORE_POWERDOWN = 9;
struct RenderQueue {
  int ends = 0;
  bool ThreadFrameTimed(int timeout) { assert(timeout == 1); return false; }
  void ThreadEnd() { ++ends; }
} queue;
RenderQueue *ctx = &queue;
int pthread_join(int, void *) { ++joins; return 0; }
}
FUNCTION
int main() {
  using namespace Libretro;
  assert(!brum_retro_stop_step());
  std::printf("Late frame reset: powerdown=%d joins=%d\n", coreState == CORE_POWERDOWN, joins);
  assert(coreState == CORE_POWERDOWN && joins == 0 && queue.ends == 0);
  emuThreadState = EmuThreadState::STOPPED;
  assert(brum_retro_stop_step());
  assert(joins == 1 && queue.ends == 1);
}
'''.replace('FUNCTION', self.stop_function())
        self.run_fixture(source)

    def run_fixture(self, source):
        with tempfile.TemporaryDirectory(prefix="brum-stop-step-") as temporary:
            directory = Path(temporary)
            cpp = directory / "stop_step.cpp"
            executable = directory / ("stop_step.exe" if os.name == "nt" else "stop_step")
            cpp.write_text(source, encoding="utf-8")
            compiler = shutil.which("clang++") or shutil.which("g++")
            if compiler:
                command = [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror", str(cpp), "-o", str(executable)]
            elif os.name == "nt":
                vcvars = Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Microsoft Visual Studio/2022/Community/VC/Auxiliary/Build/vcvars64.bat"
                self.assertTrue(vcvars.is_file(), "C++ compiler required")
                command = f'cmd /d /s /c ""{vcvars}" >nul && cl /nologo /std:c++17 /EHsc /W4 /WX "{cpp}" /Fe:"{executable}""'
            else:
                self.fail("C++ compiler required")
            built = subprocess.run(command, cwd=directory, text=True, capture_output=True)
            self.assertEqual(built.returncode, 0, built.stdout + built.stderr)
            result = subprocess.run([str(executable)], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            print(result.stdout, end="")


if __name__ == "__main__":
    unittest.main()
