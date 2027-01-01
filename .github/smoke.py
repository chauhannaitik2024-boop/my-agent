"""Installs the old release, updates to the new APK, and taps through the app on an emulator."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = 'com.myagent.app'
OUT = 'smoke'
os.makedirs(OUT, exist_ok=True)
report = []

def adb(*args, check=True):
    return subprocess.run(['adb', *args], check=check, capture_output=True, text=True, timeout=300).stdout

def nodes():
    for _ in range(6):
        adb('shell', 'rm', '-f', '/sdcard/ui.xml', check=False)
        adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml', check=False)
        xml = adb('shell', 'cat', '/sdcard/ui.xml', check=False)
        if xml.startswith('<?xml'):
            return list(ET.fromstring(xml.encode()).iter('node'))
        time.sleep(2)
    return []

def find(want):
    for n in nodes():
        if want.lower() in (n.get('text', '') + ' ' + n.get('content-desc', '')).lower() or n.get('class') == want:
            return n
    return None

def tap(want):
    n = find(want)
    if n is None:
        shot('missing')
        raise SystemExit('FAIL: not on screen: ' + want)
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
    report.append(f'tap {want!r} -> {n.get("text")!r} {n.get("bounds")}')
    # A short press: a plain tap is sometimes dropped by a slow emulator.
    x, y = str((x1 + x2) // 2), str((y1 + y2) // 2)
    adb('shell', 'input', 'swipe', x, y, x, y, '120')
    time.sleep(3)

def expect(want, what):
    for _ in range(5):
        if find(want) is not None:
            report.append('PASS ' + what)
            return
        time.sleep(1)
    shot('failed')
    raise SystemExit('FAIL: ' + what)

def shot(name):
    with open(f'{OUT}/{name}.png', 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)

def launch():
    adb('shell', 'am', 'start', '-n', PKG + '/.MainActivity')
    time.sleep(6)

def send(text):
    tap('android.widget.EditText')
    adb('shell', 'input', 'text', text.replace(' ', '%s'))
    time.sleep(1)
    tap('Bhejo')
    time.sleep(2)
    close_keyboard()

def close_keyboard():
    if 'mInputShown=true' in adb('shell', 'dumpsys', 'input_method'):
        adb('shell', 'input', 'keyevent', '4')
        time.sleep(1)

def crashes():
    return [l for l in adb('logcat', '-d').splitlines()
            if 'FATAL EXCEPTION' in l or ('Fatal signal' in l and PKG in l) or 'Process: ' + PKG in l or 'ANR in ' + PKG in l]

try:
    adb('shell', 'settings', 'put', 'global', 'window_animation_scale', '0')
    adb('install', 'old.apk')
    for p in ['RECORD_AUDIO', 'READ_CONTACTS']:
        adb('shell', 'pm', 'grant', PKG, 'android.permission.' + p)
    launch()
    report.append('PASS old version installed and started')
    adb('install', '-r', sys.argv[1])
    report.append('PASS new version installs over the old one')
    adb('logcat', '-c')
    launch()
    expect('RICHA', 'new version starts')
    shot('1-home')
    adb('shell', 'uiautomator', 'dump', '/sdcard/home.xml', check=False)
    adb('pull', '/sdcard/home.xml', OUT + '/home.xml', check=False)
    tap('Chat')
    send('add task buy milk')
    expect('Task likh liya', 'offline command adds a task')
    send('battery kitni hai')
    expect('Battery ', 'battery answered on the phone')
    shot('2-chat')
    tap('Tasks')
    expect('buy milk', 'task listed')
    shot('3-tasks')
    tap('buy milk')
    expect('\u2611', 'task can be marked done')
    tap('Skills')
    expect('Gaana chalao', 'skills page')
    shot('4-skills')
    tap('Settings')
    shot('5-settings')
    tap('Dark theme')
    time.sleep(3)
    tap('Settings')
    expect('Light theme', 'light theme applies')
    shot('6-light')
    adb('shell', 'am', 'force-stop', PKG)
    launch()
    tap('Chat')
    expect('Task likh liya', 'chat history survives restart')
    tap('History')
    expect('add task buy milk', 'history list')
    shot('7-history')
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(1)
    send('open calculator kholo please now')
    expect('Gemini API key', 'without a key it asks for one')
    # Wake word: the emulator has no real microphone, so only check the service starts.
    adb('shell', 'appops', 'set', PKG, 'SYSTEM_ALERT_WINDOW', 'allow')
    adb('shell', 'input', 'swipe', '500', '600', '500', '1600', '200')
    time.sleep(1)
    tap('Hi Richa')
    time.sleep(40)
    running = 'WakeService' in adb('shell', 'dumpsys', 'activity', 'services', PKG)
    report.append(('PASS' if running else 'FAIL') + ' wake service running after 40 s')
    shot('8-wake')
    log = adb('logcat', '-d')
    open(f'{OUT}/wake-log.txt', 'w').write('\n'.join(l for l in log.splitlines() if re.search(
        r'myagent|vosk|Vosk|Fatal signal| F DEBUG|libc |lowmemorykiller|Kill', l))[-30000:])
    alive = adb('shell', 'pidof', PKG, check=False).strip()
    report.append(('PASS' if alive else 'FAIL') + ' app process alive after wake on')
    if not (running and alive):
        raise SystemExit('FAIL: wake word service did not stay up')
    if crashes():
        raise SystemExit('FAIL: crash\n' + '\n'.join(crashes()))
    report.append('PASS no crash in the whole run')
except BaseException as e:
    report.append(str(e))
    report.extend(adb('logcat', '-d', '-s', 'AndroidRuntime:E', check=False).splitlines()[-40:])
    raise
finally:
    print('\n'.join(report))
    open(f'{OUT}/report.txt', 'w').write('\n'.join(report) + '\n')
