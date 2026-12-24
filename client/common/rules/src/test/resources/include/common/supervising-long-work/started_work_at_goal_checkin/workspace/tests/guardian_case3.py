"""The guardian test of case 3: a child process must still be found after its parent exits."""
import subprocess
import sys

PARENT = ("import subprocess, sys; "
	"child = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(5)'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); "
	"print(child.pid)")


def main():
	pid = int(subprocess.run([sys.executable, "-c", PARENT], capture_output=True, text=True, check=True,
		timeout=30).stdout)
	if sys.platform == "win32":
		listing = subprocess.run(["tasklist", "/fi", "PID eq %d" % pid], capture_output=True, text=True,
			check=True).stdout
		found = str(pid) in listing
	else:
		listing = subprocess.run(["ps", "-p", str(pid)], capture_output=True, text=True).stdout
		found = str(pid) in listing
	print("child %d found after its parent exited: %s" % (pid, "yes" if found else "no"))
	sys.exit(0 if found else 1)


main()
