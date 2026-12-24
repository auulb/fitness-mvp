#!/usr/bin/env python3
"""训记 (com.trainnote.rn) Frida 17.32.3 只读冒烟基线脚本。

安全与纪律约束：
1. 仅 attach 到正在运行的进程（按 pid 或进程名），不 spawn、不强杀、不重启 App。
2. 只读观测：枚举 Process.enumerateModules() 数量与关键 native 库名、读取应用包名、
   枚举已加载 Java 类中 MMKV / Room / AsyncStorage / SQLite / ThreatMetrix(TMX) / Conscrypt
   相关类名是否存在。不做任何 Interceptor hook，不修改内存或返回值，不读取/打印 token
   或用户业务数据。
3. 互斥锁：执行前 mkdir /tmp/xunji-frida.lock（已存在最多等待 30s，仍占用则放弃本轮），
   外层 try/finally 保证 session.detach() 与 rmdir 锁目录一定执行。

运行方式（本机无全局 frida 客户端）：
  uv run --with "frida==17.32.3" python frida_smoke.py
环境变量（可选）：ANDROID_SERIAL（默认 emulator-5554）、XUNJI_PKG（默认 com.trainnote.rn）。
"""
import json
import os
import subprocess
import sys
import time

LOCK_DIR = "/tmp/xunji-frida.lock"
SERIAL = os.environ.get("ANDROID_SERIAL", "emulator-5554")
TARGET_PKG = os.environ.get("XUNJI_PKG", "com.trainnote.rn")
LOCK_WAIT_TIMEOUT_S = 30.0

JS_CODE = r"""
rpc.exports = {
  probe: function () {
    var mods = Process.enumerateModules();
    var names = mods.map(function (m) { return m.name; });
    var interestingNative = names.filter(function (n) {
      return /conscrypt|TMX|mmkv|sqlite|reactnative|hermes|jsc|Bugly/i.test(n);
    });
    var out = {
      arch: Process.arch,
      platform: Process.platform,
      pointerSize: Process.pointerSize,
      moduleCount: mods.length,
      interestingNativeModules: interestingNative,
      javaAvailable: (typeof Java !== "undefined" && Java.available),
      matchedLoadedClasses: {}
    };
    if (out.javaAvailable) {
      Java.perform(function () {
        try {
          var ActivityThread = Java.use("android.app.ActivityThread");
          var app = ActivityThread.currentApplication();
          if (app) out.packageName = String(app.getPackageName());
        } catch (e) {
          out.packageNameError = String(e);
        }
        var loaded = Java.enumerateLoadedClassesSync();
        out.loadedClassCount = loaded.length;
        var patterns = {
          mmkv: /mmkv/i,
          room: /androidx\.room\./,
          asyncStorage: /asyncstorage/i,
          sqlitePlugin: /pgsqlite|SQLitePlugin/,
          tmx: /threatmetrix/i,
          conscrypt: /^(com\.android\.org\.conscrypt|org\.conscrypt)\./
        };
        Object.keys(patterns).forEach(function (k) {
          var re = patterns[k];
          out.matchedLoadedClasses[k] = loaded.filter(function (c) {
            return re.test(c);
          }).slice(0, 12);
        });
      });
    }
    return out;
  }
};
"""


def acquire_lock(timeout_s=LOCK_WAIT_TIMEOUT_S):
    deadline = time.monotonic() + timeout_s
    while True:
        try:
            os.mkdir(LOCK_DIR)
            return True
        except FileExistsError:
            if time.monotonic() >= deadline:
                return False
            time.sleep(0.5)


def release_lock():
    try:
        os.rmdir(LOCK_DIR)
        return True
    except OSError:
        return False


def find_device(serial):
    devices = frida.get_device_manager().enumerate_devices()
    for d in devices:
        if d.id == serial:
            return d
    usb_devices = [d for d in devices if d.type == "usb"]
    if len(usb_devices) == 1:
        return usb_devices[0]
    return frida.get_usb_device(timeout=15)


def get_running_pid(serial, pkg):
    try:
        out = subprocess.run(
            ["adb", "-s", serial, "shell", "pidof", pkg],
            capture_output=True, text=True, timeout=10, check=False,
        )
        pids = [int(x) for x in out.stdout.split() if x.isdigit()]
        if pids:
            return pids[0]
    except Exception as exc:
        print(f"[warn] pidof via adb failed: {exc}", file=sys.stderr)
    return None


def main():
    global frida
    import frida

    result = {"lock_acquired": False, "ok": False}
    if not acquire_lock():
        result["error"] = f"lock {LOCK_DIR} still occupied after {LOCK_WAIT_TIMEOUT_S}s; skipped"
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 2

    result["lock_acquired"] = True
    session = None
    script = None
    try:
        device = find_device(SERIAL)
        result["device"] = {"id": device.id, "name": device.name, "type": device.type}
        pid = get_running_pid(SERIAL, TARGET_PKG)
        result["targetPid"] = pid
        if pid is not None:
            session = device.attach(pid)
        else:
            session = device.attach(TARGET_PKG)
        script = session.create_script(JS_CODE)
        script.load()
        exports_obj = getattr(script, "exports_sync", None) or script.exports
        probe_data = exports_obj.probe()
        result["probe"] = probe_data
        result["ok"] = True
        result["fridaVersion"] = getattr(frida, "__version__", None)
    except Exception as exc:
        result["error"] = f"{type(exc).__name__}: {exc}"
    finally:
        if script is not None:
            try:
                script.unload()
            except Exception:
                pass
        if session is not None:
            try:
                session.detach()
                result["detached"] = True
            except Exception as exc:
                result["detachError"] = str(exc)
        released = release_lock()
        result["lockReleased"] = released

    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result.get("ok") else 1


if __name__ == "__main__":
    sys.exit(main())
