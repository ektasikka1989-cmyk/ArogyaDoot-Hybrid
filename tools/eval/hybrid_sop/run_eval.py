"""
ArogyaDoot Hybrid - Ask SOP phone run, fully automatic.

Connect the phone by USB (unlocked, USB debugging allowed), then from E:\\Arogyadoot-Gemini run:
    py tools\\eval\\hybrid_sop\\run_eval.py            (build + install + offline run + cloud run)
    py tools\\eval\\hybrid_sop\\run_eval.py --no-build  (use the APK already built)
    py tools\\eval\\hybrid_sop\\run_eval.py --mode offline   (or --mode cloud)

What it does:
  1. builds the debug APK (gradlew assembleDebug) and installs it with "adb install -r" (app data kept);
  2. copies sop_eval_questions.txt to the phone;
  3. offline run: turns airplane mode ON, Local first, starts the app's Ask SOP question run, waits for every answer;
  4. cloud run: turns airplane mode OFF, Cloud first, runs the same questions;
  5. copies the answers and the AI timing log back into tools\\eval\\hybrid_sop\\results\\.
Nothing on the phone is deleted except the previous answers file of this run. Airplane mode is switched back OFF at the end.
"""
import argparse, datetime, json, os, pathlib, subprocess, sys, time

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[2]
PKG = "com.arogyadoot.hybrid"
ACTIVITY = f"{PKG}/com.example.arfas.MainActivity"
DEV_DIR = f"/sdcard/Android/data/{PKG}/files"
QUESTIONS = HERE / "sop_eval_questions.txt"
RESULTS = HERE / "results"
ADB = pathlib.Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk" / "platform-tools" / "adb.exe"
JAVA_HOME = r"C:\Program Files\Android\Android Studio\jbr"
LOG_TAGS = ["SopAudit:*", "ArogyaGemini:*", "ArogyaDemo:*", "MainActivity:*", "AndroidRuntime:E", "*:S"]


def say(msg):
    print(f"[{datetime.datetime.now():%H:%M:%S}] {msg}", flush=True)


def adb(*args, check=True, timeout=600):
    r = subprocess.run([str(ADB), *args], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout)
    if check and r.returncode != 0:
        raise SystemExit(f"adb {' '.join(args)} failed: {r.stdout}{r.stderr}")
    return (r.stdout + r.stderr).strip()


def questions():
    return [l.strip() for l in QUESTIONS.read_text(encoding="utf-8-sig").splitlines() if l.strip() and not l.startswith("#")]


def check_phone():
    if not ADB.exists():
        raise SystemExit(f"adb not found at {ADB}. Install 'Android SDK Platform-Tools' in Android Studio.")
    out = adb("devices")
    lines = [l for l in out.splitlines()[1:] if l.strip()]
    if not lines:
        raise SystemExit("No phone found. Connect it by USB, unlock it and tap 'Allow USB debugging'.")
    if "unauthorized" in out:
        raise SystemExit("Phone not authorised: unlock it and accept the USB debugging prompt, then run again.")
    say("Phone: " + adb("shell", "getprop", "ro.product.model") + ", Android " + adb("shell", "getprop", "ro.build.version.release"))


def build_and_install():
    say("Building the app (10-30 minutes)...")
    env = dict(os.environ, JAVA_HOME=JAVA_HOME)
    log = ROOT / "build_hybrid.log"
    with open(log, "w", encoding="utf-8", errors="replace") as f:
        r = subprocess.run(["cmd", "/c", "gradlew.bat", "assembleDebug"], cwd=ROOT, env=env, stdout=f, stderr=subprocess.STDOUT)
    text = log.read_text(encoding="utf-8", errors="replace")
    if r.returncode != 0 or "BUILD SUCCESSFUL" not in text:
        raise SystemExit(f"Build failed - see {log}. Tell Claude.")
    say("Build successful. Installing...")
    out = adb("install", "-r", str(ROOT / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"), check=False, timeout=900)
    if "Success" not in out:
        raise SystemExit("Install failed: " + out)
    say("Installed.")


def airplane(on):
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable" if on else "disable", check=False)
    time.sleep(4)
    state = adb("shell", "settings", "get", "global", "airplane_mode_on", check=False).strip()
    if state != ("1" if on else "0"):
        input(f"Please switch airplane mode {'ON' if on else 'OFF'} on the phone yourself, then press Enter here...")
    if not on:
        say("Waiting 20 s for the network...")
        time.sleep(20)


def answers_count():
    out = adb("shell", f"cat {DEV_DIR}/sop_eval_answers.jsonl 2>/dev/null | wc -l", check=False)
    try:
        return int(out.split()[-1])
    except (ValueError, IndexError):
        return 0


def run_mode(mode, n, stamp):
    cloud = mode == "cloud"
    say(f"=== {mode.upper()} run: {n} questions ({'Cloud first, internet on' if cloud else 'Local first, airplane mode'}) ===")
    airplane(not cloud)
    adb("shell", "rm", "-f", f"{DEV_DIR}/sop_eval_answers.jsonl", check=False)
    adb("logcat", "-c", check=False)
    adb("shell", "am", "start", "-S", "-n", ACTIVITY, "--ez", "arogya_sop_eval", "true", "--ez", "arogya_cloud_first", "true" if cloud else "false")
    started = time.time()
    last, last_change = 0, time.time()
    while True:
        time.sleep(20)
        done = answers_count()
        if done != last:
            last, last_change = done, time.time()
            say(f"{mode}: {done}/{n} answered ({(time.time() - started) / 60:.0f} min)")
        if done >= n:
            break
        if time.time() - last_change > 8 * 60:
            say(f"No new answer for 8 minutes - stopping the {mode} run and saving what there is.")
            break
    RESULTS.mkdir(exist_ok=True)
    out = RESULTS / f"{mode}_{stamp}.jsonl"
    adb("pull", f"{DEV_DIR}/sop_eval_answers.jsonl", str(out), check=False)
    (RESULTS / f"{mode}_{stamp}_log.txt").write_text(adb("logcat", "-d", "-v", "time", *LOG_TAGS, check=False), encoding="utf-8")
    summary(out)
    return out


def summary(path):
    if not path.exists():
        say(f"No answers file saved ({path.name}).")
        return
    rows = [json.loads(l) for l in path.read_text(encoding="utf-8").splitlines() if l.strip()]
    by = {}
    for r in rows:
        by[r.get("status", "error")] = by.get(r.get("status", "error"), 0) + 1
    ms = [r.get("ms", 0) for r in rows if r.get("ms")]
    say(f"Saved {path.name}: {len(rows)} answers, statuses {by}, average {sum(ms) / max(1, len(ms)) / 1000:.0f} s")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--mode", choices=["offline", "cloud", "both"], default="both")
    ap.add_argument("--no-build", action="store_true")
    a = ap.parse_args()
    check_phone()
    if not a.no_build:
        build_and_install()
    qs = questions()
    adb("shell", "mkdir", "-p", DEV_DIR, check=False)
    adb("push", str(QUESTIONS), f"{DEV_DIR}/sop_eval_questions.txt")
    adb("shell", "svc", "power", "stayon", "usb", check=False)
    stamp = datetime.datetime.now().strftime("%Y%m%d_%H%M")
    try:
        for mode in (["offline", "cloud"] if a.mode == "both" else [a.mode]):
            run_mode(mode, len(qs), stamp)
    finally:
        airplane(False)
        adb("shell", "svc", "power", "stayon", "false", check=False)
    say(f"Finished. Results are in {RESULTS}. Tell Claude 'done'.")


if __name__ == "__main__":
    main()
