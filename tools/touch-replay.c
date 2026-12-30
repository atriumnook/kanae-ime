// 標準入力の「時刻(マイクロ秒) 種類 番号 値」を、その時刻に入力デバイスへ書く。typing-check.py が端末の上で動かす。
// adb の input コマンドは1回の起動に100ミリ秒以上かかり、人が打つ速さを再現できない。
#include <fcntl.h>
#include <linux/input.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

int main(int argc, char** argv) {
  int fd = argc > 1 ? open(argv[1], O_WRONLY) : -1;
  if (fd < 0) return perror("open"), 1;
  struct timespec start;
  clock_gettime(CLOCK_MONOTONIC, &start);
  long at;
  int type, code, value;
  while (scanf("%ld %d %d %d", &at, &type, &code, &value) == 4) {
    long ns = start.tv_nsec + (at % 1000000) * 1000;
    struct timespec due = {start.tv_sec + at / 1000000 + ns / 1000000000, ns % 1000000000};
    clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &due, NULL);
    struct input_event e;
    memset(&e, 0, sizeof e);
    e.type = type, e.code = code, e.value = value;
    if (write(fd, &e, sizeof e) != sizeof e) return perror("write"), 1;
  }
  return 0;
}
