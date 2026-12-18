#!/usr/bin/env python3
"""R1c: run each benchmark flavor on the (x86_64, software) emulator with Airplane Mode on and pull its results.json.
Usage: emulator_bench.py OUTDIR APKDIR spec [spec...]   spec = flavor or flavor:variant (APKDIR holds <flavor>-<variant>.apk, variant default 'all')"""
import json, subprocess, sys, time, os
out, apkdir, flavors = sys.argv[1], sys.argv[2], sys.argv[3:]
os.makedirs(out, exist_ok=True)
def adb(*a, check=True, timeout=300):
    r = subprocess.run(["adb", *a], capture_output=True, text=True, timeout=timeout)
    if check and r.returncode: print("adb", a, r.stdout[-500:], r.stderr[-500:])
    return r.stdout
env = {"abilist": adb("shell", "getprop", "ro.product.cpu.abilist").strip(), "sdk": adb("shell", "getprop", "ro.build.version.sdk").strip(),
       "note": "x86_64 emulator with software rendering; speed and RAM are NOT those of a real ARM phone"}
adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False); time.sleep(3)
env["airplane_mode_on"] = adb("shell", "settings", "get", "global", "airplane_mode_on").strip()
env["default_route"] = adb("shell", "ip", "route", check=False).strip()
json.dump(env, open(f"{out}/emulator-env.json", "w"), indent=1); print(env)
for spec in flavors:
    base, _, variant = spec.partition(":"); variant = variant or "all"; fl = f"{base}-{variant}"
    pkg = f"ir.bushehrnavigator.routingbench.{base}"
    print("==", fl); adb("uninstall", pkg, check=False); adb("install", "-r", f"{apkdir}/{fl}.apk")
    open(f"{out}/{fl}-package-abi.txt", "w").write(adb("shell", "dumpsys", "package", pkg, check=False))
    adb("logcat", "-c"); adb("shell", "am", "force-stop", pkg)
    adb("shell", "am", "start", "-n", f"{pkg}/ir.bushehrnavigator.routingbench.MainActivity")
    done = None; t0 = time.time()
    while time.time() - t0 < 900:
        log = adb("logcat", "-d", "-s", "BENCH:I", "BENCH:E", check=False)
        if "BENCH_DONE" in log or "BENCH_CRASH" in log: done = log; break
        time.sleep(5)
    open(f"{out}/{fl}-logcat.txt", "w").write(done or adb("logcat", "-d", "-s", "BENCH:I", check=False))
    print("finished:", bool(done), f"wall {time.time()-t0:.0f}s")
    pid = adb("shell", "pidof", pkg, check=False).strip()
    if pid: open(f"{out}/{fl}-proc-status.txt", "w").write(adb("shell", "cat", f"/proc/{pid.split()[0]}/status", check=False))
    open(f"{out}/{fl}-dumpsys-meminfo.txt", "w").write(adb("shell", "dumpsys", "meminfo", pkg, check=False))
    open(f"{out}/{fl}-results.json", "w").write(adb("shell", "run-as", pkg, "cat", "files/results.json", check=False))
    with open(f"{out}/{fl}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    adb("shell", "am", "force-stop", pkg)
