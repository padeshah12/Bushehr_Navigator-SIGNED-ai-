# R1 evidence index
- `run-50272988203/` — first full CI run. Graph, APK sizes, `rallista-all` (x86_64) results are valid. The `mapmap-*` files in it are **invalid** (the bench activity was created twice and two threads ran at once); kept only as a record of the retry.
- `run-50279682542/` — final run after the guard: `mapmap-all` (x86_64), `mapmap-arm64` and `rallista-arm64` (arm64 under translation). `*-package-abi.txt` shows `primaryCpuAbi`.
- Large files (APKs, `city-tiles.tar.gz`, `*.png`) are in the pre-release `routing-r1-50279682542` / `routing-r1-50272988203`, not in git.
- `loaded_native_lib` is absent from the results (the intended code did not get inserted); the package ABI dumps are the ABI evidence.
