// 本物の .so をはさみ、呼ばれた中身を KANAE_TRACE のファイルに書き出す。ABI 1 と 2 のどちらにも使う
#include <dlfcn.h>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <string>
struct Limit { int32_t ms; const int32_t* stop; };
static void* Real(const char* name) {
  static void* lib = dlopen(std::getenv("KANAE_REAL"), RTLD_NOW | RTLD_LOCAL);
  void* f = lib ? dlsym(lib, name) : nullptr;
  if (!f) { std::fprintf(stderr, "%s\n", dlerror()); std::abort(); }
  return f;
}
static void Trace(std::initializer_list<std::string> fields) {
  static FILE* file = std::fopen(std::getenv("KANAE_TRACE"), "w");
  for (const std::string& f : fields) std::fprintf(file, "%s\x1e", f.c_str());
  std::fputc('\n', file);
  std::fflush(file);
}
extern "C" {
uint32_t kanae_zenz_abi() { return reinterpret_cast<uint32_t (*)()>(Real("kanae_zenz_abi"))(); }
void* kanae_zenz_open(const char* m, int t) { return reinterpret_cast<void* (*)(const char*, int)>(Real("kanae_zenz_open"))(m, t); }
void kanae_zenz_close(void* h) { reinterpret_cast<void (*)(void*)>(Real("kanae_zenz_close"))(h); }
#if ABI == 1
int kanae_zenz_read(void* h, const char* p, const char* t, float* g, Limit l) {
  Trace({"read", p, "", t});
  return reinterpret_cast<int (*)(void*, const char*, const char*, float*, Limit)>(Real("kanae_zenz_read"))(h, p, t, g, l);
}
#else
int kanae_zenz_read(void* h, const char* p, const char* x, const char* t, float* g, Limit l) {
  Trace({"read", p, x, t});
  return reinterpret_cast<int (*)(void*, const char*, const char*, const char*, float*, Limit)>(Real("kanae_zenz_read"))(h, p, x, t, g, l);
}
#endif
int kanae_zenz_score(void* h, const char* p, const char* x, const char* c, size_t n, int e, float* s, Limit l) {
  Trace({"score", p, x, c, std::to_string(e)});
  return reinterpret_cast<int (*)(void*, const char*, const char*, const char*, size_t, int, float*, Limit)>(Real("kanae_zenz_score"))(h, p, x, c, n, e, s, l);
}
int kanae_zenz_write(void* h, const char* p, char* o, size_t n, Limit l) {
  return reinterpret_cast<int (*)(void*, const char*, char*, size_t, Limit)>(Real("kanae_zenz_write"))(h, p, o, n, l);
}
}
