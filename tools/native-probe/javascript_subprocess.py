import json
import subprocess

# The debug controller supplies only its fixed probe commands and private paths.
request = json.loads(probe_executable)
with subprocess.Popen(
    request["command"], shell=False, stdin=subprocess.DEVNULL,
    stdout=subprocess.PIPE, stderr=subprocess.PIPE, encoding="utf-8",
) as child:
    timed_out = False
    try:
        stdout, stderr = child.communicate(timeout=request["timeout"])
    except subprocess.TimeoutExpired:
        timed_out = True
        child.kill()
        stdout, stderr = child.communicate(timeout=5)

probe_report = json.dumps({
    "exit": child.returncode, "stdout": stdout, "stderr": stderr, "timedOut": timed_out,
})
