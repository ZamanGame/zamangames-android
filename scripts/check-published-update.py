"""Disposable AVD only. Never signs in, publishes, or loads a real game."""
import hashlib
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

apk, out = (pathlib.Path(p) for p in sys.argv[1:])
out.mkdir(exist_ok=True)
PKG = 'com.sanasoftware.zamangames'
LOG = f'/data/user/0/{PKG}/files/zg-log.txt'
NAME = 'Zaman Update Retention Fixture'
NETWORK_ERROR = 'النت قطع. جرّب تاني.'


def adb(*args, binary=False, check=True, timeout=30):
    p = subprocess.run(['adb', *args], capture_output=True, check=False, timeout=timeout)
    if check and p.returncode:
        raise RuntimeError(f'adb {args[0]}: {(p.stdout+p.stderr).decode(errors="replace").strip()}')
    return p.stdout if binary else p.stdout.decode(errors='replace')


def snap(name):
    p = adb('exec-out', 'screencap', '-p', binary=True)
    assert p.startswith(b'\x89PNG\r\n\x1a\n')
    (out / (name + '.png')).write_bytes(p)


def dump():
    adb('shell', 'uiautomator', 'dump', '/sdcard/zg-test-window.xml', check=False, timeout=15)
    s = adb('exec-out', 'cat', '/sdcard/zg-test-window.xml', check=False)
    try:
        return list(ET.fromstring(s).iter('node'))
    except ET.ParseError:
        return []


def node(text, seconds=30):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        for n in dump():
            if any(text in n.get(k, '') for k in ('text', 'content-desc', 'resource-id')) and n.get('bounds') not in ('', '[0,0][0,0]'):
                return n
        time.sleep(.3)
    raise RuntimeError(f'Not visible: {text!r}')


def tap(text, seconds=30):
    n = node(text, seconds)
    x0, y0, x1, y1 = map(int, re.findall(r'\d+', n.get('bounds', '')))
    if x1 <= x0 or y1 <= y0:
        raise RuntimeError(f'Element has no tappable bounds: {text!r}')
    adb('shell', 'input', 'tap', str((x0+x1)//2), str((y0+y1)//2))


def optional(text):
    try:
        tap(text, 6)
    except RuntimeError:
        pass


def boot_app():
    adb('shell', 'am', 'force-stop', PKG)
    print(adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity').strip(), flush=True)


def version(code):
    s = adb('shell', 'dumpsys', 'package', PKG)
    assert re.search(r'\bversionCode='+str(code)+r'\b', s)


def install(name, code):
    result = adb('install', '-r', str(apk/name), timeout=90)
    print(name, result.strip(), flush=True)
    assert 'Success' in result
    version(code)


def prefs():
    return adb('exec-out', 'cat', f'/data/user/0/{PKG}/shared_prefs/zaman.xml', check=False)


def settings_view():
    tap('إعدادات')
    tap('الصورة والشاشة')


def check_library_and_settings(label):
    tap('كل الألعاب (1)')
    node(NAME)
    snap(label+'-library')
    settings_view()
    node('الأصلي')
    assert re.search(r'name="pictureShape"[^>]*>orig<', prefs()), 'selected picture shape not persisted'
    snap(label+'-settings')


def stored_state():
    base = f'/data/user/0/{PKG}'
    library = adb('exec-out', 'cat', base+'/files/list-cache.json', binary=True, check=False)
    assert NAME.encode() in library, 'App library cache does not yet contain the test game'
    saved = prefs()
    assert re.search(r'name="pictureShape"[^>]*>orig<', saved), 'Saved pictureShape=orig missing'
    fixture = adb('exec-out', 'cat', '/sdcard/ZamanGames/NES/'+NAME+'.nes', binary=True, check=False)
    assert fixture == b'fixture for library index only'
    return tuple(hashlib.sha256(x).hexdigest() for x in (library, fixture, b'pictureShape=orig'))


def retention_only(uid):
    base = f'/data/user/0/{PKG}'
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', f'''printf '%s' '<map><string name="pictureShape">orig</string></map>' > {base}/shared_prefs/zaman.xml && chown {uid}:{uid} {base}/shared_prefs/zaman.xml && restorecon {base}/shared_prefs/zaman.xml''')
    boot_app()
    for _ in range(60):
        try:
            before = stored_state()
            break
        except AssertionError:
            time.sleep(1)
    else:
        raise RuntimeError('App did not generate a library index that contains the fixture')
    snap('01-before-upgrade')
    adb('shell', 'am', 'force-stop', PKG)
    before = stored_state()
    print('164: index, game file and chosen setting hashes', *before, flush=True)
    install('new.apk', 167)
    after_install = stored_state()
    assert after_install == before, 'Data changed during install -r'
    print('167 before launch: index, game file and chosen setting hashes', *after_install, flush=True)
    for name in ('02-after-upgrade', '03-after-reopen'):
        boot_app()
        time.sleep(8)
        assert adb('shell', 'pidof', PKG, check=False).strip(), 'App process did not stay alive'
        version(167)
        after_open = stored_state()
        assert after_open[1:] == before[1:], 'Game file or saved setting changed after reopen'
        print(name, 'versionCode=167; index still contains fixture; hashes', *after_open, flush=True)
        snap(name)
    print('PASS: same two published APKs; install -r kept private library index, game file and pictureShape=orig; app opened twice', flush=True)


try:
    print('Android', adb('shell', 'getprop', 'ro.build.version.release').strip(),
          'SDK', adb('shell', 'getprop', 'ro.build.version.sdk').strip(),
          'ABIs', adb('shell', 'getprop', 'ro.product.cpu.abilist').strip(), flush=True)
    install('old.apk', 164)
    print(adb('root').strip(), flush=True)
    adb('wait-for-device', timeout=45)
    if adb('shell', 'id', '-u').strip() != '0':
        raise RuntimeError('The disposable image does not permit root for observability and diagnostics opt-out')
    # Opt out before first launch. No emulator sessions should reach production diagnostics.
    uid = adb('shell', 'stat', '-c', '%u', f'/data/user/0/{PKG}').strip()
    assert uid.isdigit()
    adb('shell', f'''mkdir -p /data/user/0/{PKG}/shared_prefs && printf '%s' '<map><string name="choice">no</string></map>' > /data/user/0/{PKG}/shared_prefs/zg_diag.xml && chown -R {uid}:{uid} /data/user/0/{PKG}/shared_prefs && restorecon -R /data/user/0/{PKG}/shared_prefs''')
    adb('shell', 'appops', 'set', PKG, 'MANAGE_EXTERNAL_STORAGE', 'allow')
    adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS', check=False)
    adb('shell', "mkdir -p /sdcard/ZamanGames/NES; printf 'fixture for library index only' > '/sdcard/ZamanGames/NES/Zaman Update Retention Fixture.nes'")
    if __import__('os').environ.get('ZG_RETENTION_ONLY') == '1':
        retention_only(uid)
        sys.exit(0)
    boot_app()
    node('نزّل التحديث', 60)
    snap('01-update-available-on-164')
    tap('بعدين')
    optional('تخطّي الشرح')
    optional('بعدين')
    optional('حدّث القائمة')
    settings_view()
    tap('الأصلي')
    for _ in range(40):
        if re.search(r'name="pictureShape"[^>]*>orig<', prefs()):
            break
        time.sleep(.25)
    else:
        raise RuntimeError('Picture shape tap did not persist orig')
    snap('02-setting-chosen-before-upgrade')
    adb('shell', 'input', 'keyevent', 'BACK')
    adb('shell', 'input', 'keyevent', 'BACK')
    tap('كل الألعاب (1)')
    node(NAME)
    snap('03-library-before-upgrade')
    tap('إعدادات')
    tap('التحديثات')
    tap('افحص التحديثات')
    node('نزّل التحديث')
    # Throttle in the emulator so the cut is based on actual app progress, not a guess.
    adb('shell', 'svc wifi disable; svc data enable')
    adb('emu', 'network', 'speed', '2200')
    tap('نزّل التحديث')
    cut = None
    until = time.monotonic()+120
    while time.monotonic() < until:
        log = adb('exec-out', 'cat', LOG, check=False)
        existing = re.findall(r'UPDATE_DOWNLOAD_PROGRESS[^\n]*done=(\d+) total=(\d+)', log)
        if existing:
            done, total = map(int, existing[-1]);
            if total and .48 <= done/total <= .65:
                cut = (done, total)
                adb('shell', 'svc wifi disable; svc data disable')
                break
        time.sleep(.25)
    assert cut, 'Never observed the requested midpoint in the real updater'
    print(f'Cut at {cut[0]}/{cut[1]} reported bytes', flush=True)
    snap('04-download-interrupted')
    actual = node(NETWORK_ERROR, 215)
    print('Observed on-screen error:', actual.get('text') or actual.get('content-desc'), flush=True)
    node('جرّب تاني')
    snap('05-network-error')
    adb('shell', 'svc wifi enable; svc data enable')
    adb('emu', 'network', 'speed', 'full')
    tap('جرّب تاني')
    node('ثبّت دلّوقتي', 135)
    snap('06-app-downloaded-and-verified')
    data = adb('exec-out', 'cat', f'/data/user/0/{PKG}/cache/updates/zamangames-update.apk', binary=True, timeout=60)
    assert hashlib.sha256(data).hexdigest() == hashlib.sha256((apk/'new.apk').read_bytes()).hexdigest()
    install('new.apk', 167)
    for label in ('07-upgraded', '08-reopened'):
        boot_app()
        check_library_and_settings(label)
        adb('shell', 'input', 'keyevent', 'BACK')
        adb('shell', 'input', 'keyevent', 'BACK')
        tap('إعدادات')
        tap('التحديثات')
        node('1.0.22')
        snap(label+'-in-app-version')
    print('PASS: published APK, in-app interrupted download and retry, install -r, retained library and setting after reopen', flush=True)
except Exception:
    try:
        snap('99-failure-screen')
    except Exception:
        pass
    (out/'test-ui-labels.txt').write_text('\n'.join(str([n.get(k) for k in ('text','content-desc','resource-id','bounds')]) for n in dump() if n.get('text') or n.get('content-desc')))
    (out/'test-log-tail.txt').write_text(adb('exec-out', 'cat', LOG, check=False)[-9000:])
    raise
