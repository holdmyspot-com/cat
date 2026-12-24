# Memory Headroom: Claude Code

## Design Goals

- Give the memory reading as one prefix that the agent writes ahead of a memory-heavy program in the same Bash
	command, on Linux, WSL, Git Bash on Windows and macOS.
- Give the command that runs one build or test suite alone and prints the peak memory of its whole process tree, for
	the agent to measure before it runs two or more at once, on Linux, WSL and macOS.

## Guidance

On Linux, WSL and Git Bash on Windows, this prefix sets `cap` to the cap in MiB, or ends the command with status 75
when the cap is below 1 MiB. Set `r` to the sum, in MiB, of the caps of the memory-heavy commands that you started
earlier and that still run and of the shares of the sessions and subagents that you started and that still run, or to
0. Set `s` to the memory share in MiB that the agent that started your session or subagent gave you, or to 0 when it
gave none:

```bash
cap=$(awk -v r=0 -v s=0 '/^MemTotal:/{t=$2}/^Mem(Free|Available):/{a=$2}END{f="/sys/fs/cgroup/memory.";if((getline m<(f"max"))>0&&m!="max"){getline u<(f"current");m/=1024;u/=1024;if(m<t)t=m;if(m-u<a)a=m-u}c=a-t/10;if(a/2<c)c=a/2;if(s&&s*1024<c)c=s*1024;c-=r*1024;if(c<1024)exit 75;print int(c/1024)}' /proc/meminfo) &&
```

On macOS, write this prefix in its place:

```bash
cap=$(memory_pressure | awk -v r=0 -v s=0 -v t="$(sysctl -n hw.memsize)" '/free percentage/{a=t*$5/100}END{if(!a)exit 2;c=a-t/10;if(a/2<c)c=a/2;if(s&&s*1048576<c)c=s*1048576;c-=r*1048576;if(c<1048576)exit 75;print int(c/1048576)}') &&
```

Then use `$cap` in the program's options, for example:

```bash
<prefix> MAVEN_OPTS="$MAVEN_OPTS -Xmx$((cap*3/8))m" mvn verify -DargLine=-Xmx$((cap*3/8))m
<prefix> make -j$((cap/2048>0?cap/2048:1))
```

The Maven line divides the cap between Maven's JVM and its one test JVM, which is the default `forkCount` of 1, and
gives each heap three quarters of its half. It assumes that `forkCount` is 1 and that Maven builds one module at a
time, with no `-T`: when it does not, divide the cap among more JVMs, as the Maven bullet in the common rule's list of
options describes, including its clause on `-T`.

To wait for memory, give `wait-until` the part between `cap=$(` and the closing `)` as its `--check`.

### Measure one build before others run with it

Before two or more builds or test suites run at once, run one of them alone, unless you measured its peak on this
machine before. On Linux, WSL and macOS, this command does that: it sums the resident memory of the build's whole
process tree every second and prints the largest sum. A Gradle daemon is outside that tree, so give Gradle
`--no-daemon` for this run.

```bash
<prefix> <build> > <log> 2>&1 & p=$!; peak=0
while kill -0 $p 2>/dev/null; do
	m=$(ps -A -o pid=,ppid=,rss= | awk -v p=$p 'function sum(x,n,i,k,t){t=rss[x];n=split(kids[x],k," ");for(i=1;i<=n;i++)t+=sum(k[i]);return t}{rss[$1]=$3;kids[$2]=kids[$2]" "$1}END{print sum(p)+0}')
	[ "$m" -gt "$peak" ] && peak=$m
	sleep 1
done
wait $p; s=$?; echo "exit=$s peak=$((peak/1024)) MiB"; (exit $s)
```

A run that did not start, or that stopped before its build and tests ran, gives no peak.
