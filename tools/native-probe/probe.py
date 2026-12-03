import signal
import sys


def run_probe(executable):
    lines = []
    passed = True

    def record(label, ok, detail):
        nonlocal passed
        passed = passed and ok
        lines.append(f"{label} {'PASS' if ok else 'FAIL'} | {detail}")

    version = sys.version.split()[0]
    record("Python version", version == "3.14.10", version)
    value = eval("6 * 7")
    record("Python expression", value == 42, str(value))

    try:
        import subprocess
    except Exception as error:
        record("subprocess import", False, str(error))
        return "\n".join([*lines, "Python probe FAIL"])
    record("subprocess import", True, "imported")

    def check_exit(mode, expected, label):
        try:
            child = subprocess.run(
                [executable, mode], shell=False, capture_output=True, text=True, timeout=5
            )
        except Exception as error:
            record(label, False, f"{type(error).__name__}: {error}")
            return
        record(label, child.returncode == expected, f"exit={child.returncode}")
        record("stdout", child.stdout == "downwind-child-stdout\n", repr(child.stdout))
        record("stderr", child.stderr == "downwind-child-stderr\n", repr(child.stderr))

    check_exit("ok", 0, "Native subprocess")
    check_exit("exit7", 7, "Nonzero exit")

    try:
        with subprocess.Popen(
            [executable, "timeout"],
            shell=False,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        ) as child:
            try:
                child.communicate(timeout=2)
            except subprocess.TimeoutExpired:
                child.kill()
                stdout, stderr = child.communicate(timeout=5)
                record("Timeout", True, "TimeoutExpired after 2 s")
                record(
                    "Timeout cleanup",
                    child.returncode == -signal.SIGKILL
                    and stdout == "downwind-child-stdout\n"
                    and stderr == "downwind-child-stderr\n",
                    f"reaped exit={child.returncode}, stdout={stdout!r}, stderr={stderr!r}",
                )
            else:
                record("Timeout", False, f"exited before timeout with {child.returncode}")
    except Exception as error:
        record("Timeout", False, f"{type(error).__name__}: {error}")

    check_exit("ok", 0, "Subprocess after timeout")
    return "\n".join([*lines, f"Python probe {'PASS' if passed else 'FAIL'}"])


probe_report = run_probe(probe_executable)
