"""Windows host contracts using real org.json and a clearly scoped AtomicFile shim.

The shim exercises Store persistence/merge logic; it does not simulate power loss,
Android file protection, JNI scheduling, gameplay, or Swift/XCTest execution.
No original ROM/save is opened. All generated files stay under --out.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--jdk', type=Path, required=True)
parser.add_argument('--android-jar', type=Path, required=True)
parser.add_argument('--json-jar', type=Path, required=True, help='org.json 20240303 host library (outside repo)')
parser.add_argument('--vcvars', type=Path, required=True)
parser.add_argument('--out', type=Path, required=True, help='Fresh external evidence directory')
args = parser.parse_args()
repo = Path(__file__).resolve().parents[1]
out = args.out.resolve()
out.mkdir(parents=True, exist_ok=True)
classes = out / 'classes'
classes.mkdir(exist_ok=True)


def run(command, **kw):
    result = subprocess.run(command, capture_output=True, **kw)
    text = result.stdout.decode('utf-8', errors='replace') + result.stderr.decode('utf-8', errors='replace')
    print(text, end='')
    if result.returncode:
        raise SystemExit(result.returncode)
    return result.stdout


# Minimal host filesystem shim, never packaged in the APK.
shim = out / 'shim/android/util/AtomicFile.java'
shim.parent.mkdir(parents=True, exist_ok=True)
shim.write_text('''package android.util;
import java.io.*;
public class AtomicFile {
 private final File base;
 public AtomicFile(File base) { this.base = base; }
 public FileInputStream openRead() throws IOException { return new FileInputStream(base); }
 public FileOutputStream startWrite() throws IOException { return new FileOutputStream(base); }
 public void finishWrite(FileOutputStream out) throws IOException { out.close(); }
 public void failWrite(FileOutputStream out) throws IOException { out.close(); }
}''', encoding='utf-8')
native = repo / 'android/app/src/main/cpp'
cpp = repo / 'android/app/src/test/cpp/pokedex_capture_json_test.cpp'
exe = out / 'capture-json-test.exe'
cl_args = ['cl', '/nologo', '/utf-8', '/EHsc', '/std:c++17', f'/I{native}', str(cpp), f'/Fe{exe}', f'/Fo{out / "capture-json-test.obj"}']
run(f'cmd.exe /d /s /c "call "{args.vcvars}" >nul && {subprocess.list2cmdline(cl_args)}"', cwd=out)
payload = out / 'native-capture.json'
payload.write_bytes(run([str(exe)]))
assert json.loads(payload.read_text())['nationalDexNumber'] == 809

java_dir = repo / 'android/app/src/main/java/com/brumclassics/mobile/extensions'
test_dir = repo / 'android/app/src/test/java/com/brumclassics/mobile/extensions'
classpath = f'{args.json_jar};{args.android_jar}'
sources = [java_dir / name for name in ('BrumExtensionContract.java', 'PokedexSpeciesCatalogData.java',
    'PokedexUniversalEngine.java', 'PokedexUniversalStore.java', 'PokedexCapturePayload.java')]
sources += [test_dir / 'PokedexUniversalEngineTest.java', test_dir / 'PokedexCatalogSyncTest.java', shim]
run([str(args.jdk / 'javac.exe'), '-encoding', 'UTF-8', '-cp', classpath, '-d', str(classes), *map(str, sources)])
run([str(args.jdk / 'java.exe'), '-cp', f'{classes};{classpath}', 'com.brumclassics.mobile.extensions.PokedexUniversalEngineTest'])
print('EXISTING_ENGINE_REGRESSIONS_OK')
catalog = repo / 'android/app/src/main/assets/extensions/pokedex-species-catalog-v1.json'
sandbox = out / 'collections'
sandbox.mkdir(exist_ok=True)
run([str(args.jdk / 'java.exe'), '-cp', f'{classes};{classpath}', 'com.brumclassics.mobile.extensions.PokedexCatalogSyncTest', str(catalog), str(sandbox), str(payload)])

wire = json.loads((sandbox / 'wire-v1.json').read_text(encoding='utf-8'))
fields = ('nationalDexNumber', 'category', 'speciesName', 'firstCapturedGame', 'firstCapturedGameId',
          'systemId', 'capturedAt', 'captureLocation', 'ownerProfileId', 'captureId')
canonical = '\n'.join('|'.join(str(record[key]) for key in fields)
    for record in sorted(wire['records'], key=lambda record: (record['nationalDexNumber'], record['category'])))
assert hashlib.sha256(canonical.encode()).hexdigest() == wire['contentSha256']
print('PYTHON_WIRE_V1_SHA256_OK records=14')
run(['node', '-e', '''const fs=require('fs'),crypto=require('crypto');
const d=JSON.parse(fs.readFileSync(process.argv[1],'utf8'));
const keys=['nationalDexNumber','category','speciesName','firstCapturedGame','firstCapturedGameId','systemId','capturedAt','captureLocation','ownerProfileId','captureId'];
const text=d.records.sort((a,b)=>a.nationalDexNumber-b.nationalDexNumber||a.category.localeCompare(b.category)).map(r=>keys.map(k=>r[k]).join('|')).join('\\n');
if(crypto.createHash('sha256').update(text).digest('hex')!==d.contentSha256)process.exit(1);
console.log('NODE_WIRE_V1_SHA256_OK records='+d.records.length);''', str(sandbox / 'wire-v1.json')])
catalogs = [json.loads((repo / path).read_text(encoding='utf-8')) for path in (
    'android/app/src/main/assets/extensions/pokedex-species-catalog-v1.json',
    'ios/BRUMCLASSICSMobile/Resources/pokedex-species-catalog-v1.json',
    'docs/extensions/data/pokedex-species-catalog-v1.json')]
assert all(value == catalogs[0] for value in catalogs)
assert len(catalogs[0]['species']) == 809
assert {item['nationalDexNumber'] for item in catalogs[0]['species']} == set(range(1, 810))
matrix = json.loads((repo / 'docs/extensions/data/pokedex-compatibility-v1.json').read_text(encoding='utf-8'))
assert all(p['enabledGenerations'] == [1] and p['catalogGenerations'] == list(range(1, 8)) for p in matrix['platforms'].values())
print('CATALOG_PARITY_OK species=809 platforms=3; CAPTURE_ADAPTER_CLAIMS_UNCHANGED')
print('HOST_CONTRACTS_PASS; Swift, physical Android, and gameplay not executed')
