# PowerShell 7, Windows x64
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$root="$PSScriptRoot/build/port"
New-Item -ItemType Directory -Force $root,"$PSScriptRoot/build/model" | Out-Null
function Get-VerifiedFile($url,$file,$hash) {
    if (!(Test-Path $file)) {
        curl.exe -fSL --retry 3 $url -o "$file.part"
        if ((Get-FileHash "$file.part").Hash -ne $hash) { throw "Checksum: $file" }
        Move-Item -LiteralPath "$file.part" -Destination $file
    }
    if ((Get-FileHash $file).Hash -ne $hash) { throw "Checksum: $file" }
}
Push-Location $root
try {
    $model=Get-Content "$PSScriptRoot/../src-ios/build.sh" | Where-Object { $_ -match '^[0-9a-f]{64} (config.json|lexicon.dict|model.safetensors|vocab.json)$' }
    if ($model.Count -ne 4) { throw 'Check iOS model manifest' }
    foreach ($entry in $model) {
        $hash,$name=$entry -split ' '
        $file="$PSScriptRoot/build/model/$name"
        $ios="$PSScriptRoot/../src-ios/model/$name"
        if (!(Test-Path $file) -and (Test-Path $ios)) { Copy-Item $ios $file }
        Get-VerifiedFile "https://huggingface.co/sizumita/mitsume-v1-nano/resolve/main/$name" $file $hash
    }

    Get-VerifiedFile https://dl.google.com/android/repository/android-ndk-r27d-windows.zip ndk.zip 82094F53E66A76B6A9EC4FC35A5076091A92DE3B91D13C5D4A7CFDB226304C59
    Get-VerifiedFile https://codeload.github.com/sizumita/mitsume-engine/tar.gz/2eb502377e1b4fcb04fdd3fa20f801dca2b86772 engine.tgz A2F3B7B9E7AC37C9DC1B6CCD22F5ACBABCC37BEFA4E0F08DDC535ADA1382EA0B
    Get-VerifiedFile https://codeload.github.com/ggml-org/ggml/tar.gz/4b326040f9303c302abf1ab9703261be2286b167 gg.tgz 551C1F83C226D1CCD13F9BE851F509791A98E81AD9B6F24FF262289DBAA7CDBD
    $ndk="$root/android-ndk-r27d"
    if (!(Test-Path "$ndk/build/cmake/android.toolchain.cmake")) { tar -xf ndk.zip }
    tar -xf engine.tgz --strip-components=1
    git -C $PSScriptRoot apply --no-index --directory=build/port "$PSScriptRoot/lm-plan-cache.patch"
    tar -xf gg.tgz -C third_party/ggml --strip-components=1
    $engineSources='crates/mitsume-ggml/src'
    Copy-Item "$PSScriptRoot/../src-ios/Engine/clauses.rs" "$engineSources/clauses.rs"
    $lib="$engineSources/lib.rs"
    $ffi="$engineSources/ffi.rs"
    (Get-Content $lib -Raw).Replace('pub mod ffi;', "pub mod clauses;`npub mod ffi;") | Set-Content $lib -NoNewline
    (Get-Content $ffi -Raw).Replace('fn fill_candidate_list(', 'pub(crate) fn fill_candidate_list(') | Set-Content $ffi -NoNewline
    if (!(Test-Path tools/bin/ninja.exe)) { python -m pip install --target tools cmake==3.31.6 ninja==1.13.2 }
    $env:Path="$root/tools/cmake/data/bin;$root/tools/bin;$env:Path"
    rustup target add aarch64-linux-android x86_64-linux-android
    $cpp='crates/mitsume-ggml/cpp/CMakeLists.txt'
    (Get-Content $cpp -Raw).Replace('GGML_NATIVE ON','GGML_NATIVE OFF').Replace('GGML_CPU_KLEIDIAI ON','GGML_CPU_KLEIDIAI OFF') | Set-Content $cpp -NoNewline
    $build='crates/mitsume-ggml/build.rs'
    $source=Get-Content $build -Raw
    foreach ($arch in 'aarch64','x86_64') {
        $abi=if ($arch -eq 'aarch64') { 'arm64-v8a' } else { 'x86_64' }
        $source.Replace('cfg.arg("-S")','cfg.arg("-DANDROID_ABI='+$abi+'").arg("-DANDROID_PLATFORM=android-26").arg("-DCMAKE_TOOLCHAIN_FILE='+$ndk.Replace('\','/')+'/build/cmake/android.toolchain.cmake").arg("-S")') | Set-Content $build -NoNewline
        cargo rustc --release --locked -p mitsume-ggml --lib --crate-type staticlib --target "$arch-linux-android"
        $out="$PSScriptRoot/build/native/$abi"
        New-Item -ItemType Directory -Force $out | Out-Null
        & "$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe" --target=$arch-linux-android26 -shared -static-libstdc++ -fPIC -O3 "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384" "-Wl,--exclude-libs,ALL" -s "$PSScriptRoot/nano.cpp" target/$arch-linux-android/release/libmitsume_ggml.a -llog -o "$out/libnano.so"
    }
} finally { Pop-Location }
