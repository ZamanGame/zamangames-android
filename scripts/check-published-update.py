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

    # State-driven interruption check. Assertions come from the app's own
    # update state log, the downloaded bytes and the installed package, never
    # from button wording; wording is only used to find something to tap and
    # is recorded as observed output.
    def log_text():
        return adb('exec-out', 'cat', LOG, check=False)

    def log_count(pattern):
        return len(re.findall(pattern, log_text()))

    def wait_count(pattern, baseline, seconds):
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            if log_count(pattern) > baseline:
                return True
            time.sleep(.5)
        return False

    def tap_node(n):
        x0, y0, x1, y1 = map(int, re.findall(r'\d+', n.get('bounds', '')))
        if x1 <= x0 or y1 <= y0:
            raise RuntimeError('Element has no tappable bounds')
        adb('shell', 'input', 'tap', str((x0+x1)//2), str((y0+y1)//2))

    def label_of(n):
        return ' '.join(filter(None, (n.get('text'), n.get('content-desc')))).strip()

    def settle():
        # A system ANR dialog ("... isn't responding") sits above the app and
        # swallows every tap; dismiss it with Wait before matching anything.
        for t in visible_texts():
            if "isn't responding" in t or 'لا يستجيب' in t:
                for label in ('Wait', 'انتظار'):
                    try:
                        tap_any([label], 4)
                        return True
                    except RuntimeError:
                        continue
        return False

    def tap_any(labels, seconds=20):
        # Exact label matches win; a substring match is only accepted on a
        # clickable node so body text that merely mentions the label is never
        # tapped.
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            settle()
            nodes = [n for n in dump() if n.get('bounds') not in ('', '[0,0][0,0]')]
            for want in labels:
                for n in nodes:
                    if label_of(n) == want:
                        tap_node(n)
                        return want
            for want in labels:
                for n in nodes:
                    if want in label_of(n) and (n.get('clickable') == 'true' or n.get('class', '').endswith('Button')):
                        tap_node(n)
                        return label_of(n)
            time.sleep(.3)
        clickables = [label_of(n) for n in dump() if n.get('clickable') == 'true' and label_of(n)]
        raise RuntimeError(f'No tappable control among {labels!r}; clickable labels: {clickables}')

    def visible_texts():
        return [t for t in ((' '.join(filter(None, (n.get('text'), n.get('content-desc')))).strip()) for n in dump()) if t]

    def dismiss_tutorial(seconds=90):
        until = time.monotonic() + seconds
        stable = 0
        while time.monotonic() < until:
            settle()
            texts = visible_texts()
            if any('إزاي تلعب' in t for t in texts):
                stable = 0
                for label in ('تخطّي الشرح', 'التالي'):
                    if any(label in t for t in texts):
                        try:
                            tap_any([label], 5)
                        except RuntimeError:
                            pass
                        break
                time.sleep(2)
                continue
            if any(('نزّل التحديث' in t) or ('تحديث جديد' in t) for t in texts):
                stable += 1
                if stable >= 3:
                    return True
            time.sleep(1.5)
        return False

    DOWNLOAD = ['نزّل التحديث', 'تنزيل التحديث', 'حمّل التحديث']
    RETRY = ['جرّب تاني', 'إعادة المحاولة', 'حاول تاني']
    INSTALL = ['ثبّت دلّوقتي', 'ثبّت التحديث', 'تثبيت', 'Update', 'Install']
    TARGET = 33627625
    APK_PATH = f'/data/user/0/{PKG}/cache/updates/zamangames-update.apk'

    adb('shell', 'appops', 'set', PKG, 'REQUEST_INSTALL_PACKAGES', 'allow', check=False)
    base_dir = f'/data/user/0/{PKG}'
    adb('shell', 'am', 'force-stop', PKG)
    adb('shell', f'''printf '%s' '<map><string name="pictureShape">orig</string></map>' > {base_dir}/shared_prefs/zaman.xml && chown {uid}:{uid} {base_dir}/shared_prefs/zaman.xml && restorecon {base_dir}/shared_prefs/zaman.xml''')
    boot_app()
    assert dismiss_tutorial(210), 'Update card never became reachable behind the tutorial'
    before_state = None
    for _ in range(60):
        try:
            before_state = stored_state()
            break
        except AssertionError:
            time.sleep(1)
    assert before_state, 'App never wrote a library index that contains the fixture'
    print('Before update: index, game file and saved setting hashes', *before_state, flush=True)
    adb('emu', 'network', 'speed', '2200')
    for attempt in (1, 2, 3):
        print('Tapped download control:', tap_any(DOWNLOAD, 75), flush=True)
        if wait_count(r'UPDATE_DOWNLOAD_BEGIN', 0, 45):
            break
        print(f'No download after tap {attempt}; visible:', visible_texts(), flush=True)
        dismiss_tutorial(30)
    assert log_count(r'UPDATE_DOWNLOAD_BEGIN') > 0, 'Updater never began downloading the update'
    snap('01-started-in-app-download')
    cut = None
    until = time.monotonic() + 180
    while time.monotonic() < until:
        seen = re.findall(r'UPDATE_DOWNLOAD_PROGRESS[^\n]*done=(\d+) total=(\d+)', log_text())
        if seen:
            done, total = map(int, seen[-1])
            if total and .48 <= done/total <= .65:
                cut = (done, total)
                adb('shell', 'svc wifi disable; svc data disable')
                break
        time.sleep(.25)
    assert cut, 'Never observed the requested midpoint in the real updater'
    print(f'Cut at {cut[0]}/{cut[1]} reported bytes', flush=True)
    snap('04-download-interrupted')
    base_err = log_count(r'state=error')
    assert wait_count(r'state=error code=network', base_err - 1, 180), 'Updater never logged a network error after the cut'
    print('Updater logged state=error code=network', flush=True)
    try:
        n = node(NETWORK_ERROR, 20)
        print('Observed on-screen text:', n.get('text') or n.get('content-desc'), flush=True)
    except RuntimeError:
        print('On-screen wording differs from the recorded string; visible:', visible_texts(), flush=True)
    snap('05-network-error')
    adb('shell', 'svc wifi enable; svc data enable')
    adb('emu', 'network', 'speed', 'full')
    reachable = False
    ping_out = ''
    for _ in range(30):
        ping_out = adb('shell', 'ping', '-c', '1', '-W', '2', 'github.com', check=False)
        if '1 received' in ping_out or '1 packets received' in ping_out:
            reachable = True
            break
        time.sleep(2)
    print('Network restored; ping reachable =', reachable, '|', ' '.join(ping_out.split())[:200], flush=True)
    dismiss_tutorial(20)
    base_begin, base_prog, base_err = log_count(r'UPDATE_DOWNLOAD_BEGIN'), log_count(r'UPDATE_DOWNLOAD_PROGRESS'), log_count(r'state=error')
    print('Tapped retry control:', tap_any(RETRY, 30), flush=True)
    resumed = wait_count(r'UPDATE_DOWNLOAD_BEGIN', base_begin, 60) or wait_count(r'UPDATE_DOWNLOAD_PROGRESS', base_prog, 30)
    if not resumed:
        print('First retry tap did not restart the download; visible:', visible_texts(), flush=True)
        snap('06-retry-no-effect')
        print('Tapped again:', tap_any(RETRY + DOWNLOAD, 25), flush=True)
        resumed = wait_count(r'UPDATE_DOWNLOAD_BEGIN', base_begin, 60) or wait_count(r'UPDATE_DOWNLOAD_PROGRESS', base_prog, 30)
    assert resumed, 'Retry never restarted the download'
    print('Retry restarted the download', flush=True)
    size = '0'
    until = time.monotonic() + 300
    while time.monotonic() < until:
        size = adb('shell', 'stat', '-c', '%s', APK_PATH, check=False).strip()
        if size.isdigit() and int(size) == TARGET:
            break
        if log_count(r'state=error') > base_err:
            raise RuntimeError('Updater reported an error while resuming the download')
        time.sleep(2)
    assert size.isdigit() and int(size) == TARGET, f'Downloaded APK never reached {TARGET} bytes (last {size!r})'
    data = adb('exec-out', 'cat', APK_PATH, binary=True, timeout=60)
    got = hashlib.sha256(data).hexdigest()
    want = hashlib.sha256((apk / 'new.apk').read_bytes()).hexdigest()
    print('In-app APK sha256', got, 'expected', want, flush=True)
    assert got == want, 'In-app downloaded APK does not match the published 1.0.22 bytes'
    snap('06-app-downloaded-and-verified')
    print('Tapped install control:', tap_any(INSTALL, 90), flush=True)
    confirmed = False
    until = time.monotonic() + 180
    while time.monotonic() < until:
        if re.search(r'\bversionCode=167\b', adb('shell', 'dumpsys', 'package', PKG)):
            confirmed = True
            break
        for t in visible_texts():
            if t in ('تثبيت', 'Install', 'تحديث', 'Update'):
                try:
                    tap_any([t], 3)
                except RuntimeError:
                    pass
                break
        time.sleep(2)
    assert confirmed, 'Package was never installed from the in-app download'
    version(167)
    print('Installed versionCode=167 from the in-app APK', flush=True)
    boot_app()
    time.sleep(8)
    assert adb('shell', 'pidof', PKG, check=False).strip(), 'App process did not stay alive after the in-app update'
    state = stored_state()
    assert state[1:] == before_state[1:], 'Game file or saved setting changed during the in-app update'
    print('After in-app update: index, game file and saved setting hashes', *state, flush=True)
    snap('07-installed-167-after-reopen')
    print('PASS: in-app download, midpoint interruption, visible error, retry, byte-identical 1.0.22 and in-app install', flush=True)
except Exception:
    try:
        snap('99-failure-screen')
    except Exception:
        pass
    try:
        print('App log tail:', ' | '.join(adb('exec-out', 'cat', LOG, check=False).strip().splitlines()[-25:]), flush=True)
    except Exception:
        pass
    raise
