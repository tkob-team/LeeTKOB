#!/usr/bin/env bash
# Repeats the run phase of a sandbox program with the exact `docker run` flags of DockerSandbox
# and prints the histogram of exit codes (0 ok, 10 CPU, 11 WALL, 12 MEMORY, 13 PROGRAM_ERROR,
# 125 supervisor error, 137 container PID 1 was SIGKILLed). Optional CPU load comes from busy
# containers. Needs Docker and the sandbox image.
#
#   scripts/sandbox-stress.sh memory 30            # 30 runs of the memory-cap program, idle
#   scripts/sandbox-stress.sh memory 60 6          # the same with 6 busy containers (--cpus=1)
#   scripts/sandbox-stress.sh memory-inspect 60 12 # re-read State.OOMKilled 4 times on exit 137
#   scripts/sandbox-stress.sh busy 8 12            # CPU-budget program under 12 busy containers
#   scripts/sandbox-stress.sh probe 1              # prints oom_score_adj of the program and PID 1
#   IMAGE=leetkob-sandbox:pa3 COMPILE_MB=512 scripts/sandbox-stress.sh memory 30
#
# Programs are the ones of backend/src/test/.../DockerSandboxTest.java (memoryCapKills...,
# busySubmissionHitsCpuBudget...) plus a probe. Nothing is written outside a temporary folder.
set -u

program=${1:?usage: sandbox-stress.sh memory|memory-inspect|busy|probe N [BUSY_CONTAINERS]}
runs=${2:?usage: sandbox-stress.sh memory|memory-inspect|busy|probe N [BUSY_CONTAINERS]}
load=${3:-0}
IMAGE=${IMAGE:-leetkob-sandbox:pa3}
COMPILE_MB=${COMPILE_MB:-512}
work=$(mktemp -d)
chmod 755 "$work"
cleanup() {
  for i in $(seq 1 "$load"); do docker rm -f "lk-stress-busy-$i" >/dev/null 2>&1; done
  rm -r "$work"
}
trap cleanup EXIT

case $program in
memory|memory-inspect)
  cat >"$work/p.cpp" <<'CPP'
#include <fstream>
#include <iostream>
#include <string>
#include <sys/mman.h>
#include <unistd.h>
int main() {
  std::string memoryLimit, swap;
  std::ifstream("/sys/fs/cgroup/memory.max") >> memoryLimit;
  std::ifstream("/sys/fs/cgroup/memory.swap.max") >> swap;
  if (memoryLimit != "67108864" || swap != "0") return 2;
  std::cout << "memory=67108864 swap=0" << std::endl;
  const size_t length = 80 * 1024 * 1024;
  const size_t block = 8 * 1024 * 1024;
  const long page = sysconf(_SC_PAGESIZE);
  if (page <= 0 || block % page != 0) return 3;
  auto memory = (volatile char*)mmap(nullptr, length, PROT_READ | PROT_WRITE,
                                    MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
  if (memory == MAP_FAILED) return 4;
  volatile size_t sum = 0;
  for (size_t start = 0; start < length; start += block) {
    for (size_t i = start; i < start + block; i += page) memory[i] = 1;
    for (size_t i = start; i < start + block; i += page) sum = sum + memory[i];
    if (sum != (start + block) / page) return 5;
    if (start == 0) std::cout << "readback_sum=" << sum << std::endl;
  }
}
CPP
  ;;
busy)
  cat >"$work/p.cpp" <<'CPP'
int main() {
  volatile unsigned counter = 0;
  while (true) counter = counter + 1;
}
CPP
  ;;
probe)
  cat >"$work/p.cpp" <<'CPP'
#include <fstream>
#include <iostream>
#include <string>
int main() {
  std::string a, b, g, key, val;
  std::ifstream("/proc/self/oom_score_adj") >> a;
  std::ifstream("/proc/1/oom_score_adj") >> b;
  std::ifstream("/sys/fs/cgroup/memory.oom.group") >> g;
  std::cout << "program_oom_score_adj=" << a << " pid1_oom_score_adj=" << b
            << " memory.oom.group=" << g;
  std::ifstream events("/sys/fs/cgroup/memory.events");
  while (events >> key >> val) {
    if (key == "oom" || key == "oom_kill" || key == "oom_group_kill") {
      std::cout << " " << key << "=" << val;
    }
  }
  std::cout << std::endl;
}
CPP
  ;;
*) echo "unknown program: $program" >&2; exit 2 ;;
esac

flags() { # memory in MB
  echo --rm --pull=never --interactive --network=none --read-only --cap-drop=ALL \
    --security-opt=no-new-privileges --user=65534:65534 --ipc=none --cgroupns=private \
    --ulimit=core=0:0 --cpus=1 --pids-limit=16 --memory="$1"m --memory-swap="$1"m \
    --log-driver=none --tmpfs=/work:rw,exec,nosuid,nodev,size=32m,mode=1777
}

length=$(stat -c %s "$work/p.cpp")
# shellcheck disable=SC2046
docker run $(flags "$COMPILE_MB") "$IMAGE" compile "$length" <"$work/p.cpp" >"$work/p.bin"
status=$?
if [ "$status" -ne 0 ]; then echo "compile exited with $status" >&2; exit 1; fi
size=$(stat -c %s "$work/p.bin")

for i in $(seq 1 "$load"); do
  docker run -d --rm --name "lk-stress-busy-$i" --cpus=1 alpine sh -c 'while :; do :; done' >/dev/null
done
[ "$load" -gt 0 ] && sleep 3

declare -A histogram
state_fmt='{{.State.Status}}\t{{.State.ExitCode}}\t{{.State.OOMKilled}}\t{{.State.StartedAt}}\t{{.State.FinishedAt}}\t{{.State.Error}}'
for run_idx in $(seq 1 "$runs"); do
  if [ "$program" = memory-inspect ]; then
    cname="lk-stress-mem-$run_idx-$$"
    run_flags=$(flags 64 | sed "s/--rm /--name=$cname /")
    # shellcheck disable=SC2086
    docker run $run_flags "$IMAGE" run 1000 "$size" <"$work/p.bin" >"$work/out" 2>/dev/null
    code=$?
    if [ "$code" -eq 137 ]; then
      echo "run=$run_idx exit=137 container=$cname"
      for delay in 0 0.05 0.1 0.15; do
        [ "$delay" != 0 ] && sleep "$delay"
        state=$(docker inspect --type=container --format "$state_fmt" "$cname" 2>&1)
        echo "  delay=${delay}s state=$state"
      done
    fi
    docker rm -f "$cname" >/dev/null 2>&1
  else
    # shellcheck disable=SC2046
    docker run $(flags 64) "$IMAGE" run 1000 "$size" <"$work/p.bin" >"$work/out" 2>/dev/null
    code=$?
  fi
  histogram[$code]=$(( ${histogram[$code]:-0} + 1 ))
done
[ "$program" = probe ] && cat "$work/out"
summary=""
for code in $(printf '%s\n' "${!histogram[@]}" | sort -n); do summary+="exit${code}=${histogram[$code]} "; done
echo "$program image=$IMAGE runs=$runs busy_containers=$load: $summary"
