# llama.cpp (폰 안 LLM)

- 출처: https://github.com/ggml-org/llama.cpp 태그 `b13151` (커밋 `f7c9e791ea1695e3c3ae5912e387d707d37284d3`, 2026-12-09)
- 라이선스: MIT (묶음 안의 `llama.cpp/LICENSE`)
- 파일: `llama.cpp-b13151.tar.xz` — SHA-256 `db3eecdad7ddc170aa6651b9943b738f0a97295c17bc05a3b2ec48ef8ffcb9ef` (CMakeLists.txt가 빌드 때 확인한다)
- 들어 있는 것(CPU 백엔드에 필요한 것만, 파일 420개):
  - `CMakeLists.txt`, `LICENSE`, `cmake/`, `include/`, `src/`
  - `ggml/CMakeLists.txt`, `ggml/cmake/`, `ggml/include/`, `ggml/src/`의 파일들과 `ggml/src/ggml-cpu/` (다른 백엔드 폴더는 뺌: 꺼져 있어 CMake가 들여다보지 않는다)
  - `vendor/CMakeLists.txt`, `vendor/hash/`, `vendor/{miniaudio,nlohmann,sheredom,stb}/CMakeLists.txt`(머리 파일은 뺌: llama·ggml은 쓰지 않는다)
  - `NUNGIL_TAG`(태그 이름 한 줄, 다 풀렸는지 보는 표시)
- 고친 것: 없음(파일을 고르기만 했다)
- 만드는 법: `tools/llama/make-tarball.sh <llama.cpp 저장소 폴더> b13151 <내보낼 폴더>` — 같은 소스면 같은 바이트가 나온다(파일 순서·시각·소유자 고정)
- 올리는 법: 새 태그로 묶음을 다시 만들어 이 폴더에 두고, `../CMakeLists.txt`의 `LLAMA_TAG`·`LLAMA_TAR_SHA256`을 바꾼다. 옛 묶음은 지운다.
