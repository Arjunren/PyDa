param([Parameter(Mandatory)]$Source,[Parameter(Mandatory)]$Ndk,[Parameter(Mandatory)]$CMake,[Parameter(Mandatory)]$Ninja)
# llama.cpp b6500, commit a7a98e0fffed794396b3fbad4dcdbbc184963645
$ErrorActionPreference='Stop'
foreach($abi in @('arm64-v8a','x86_64')){
    $build=".tooling/llama-$abi"
    & $CMake -S $Source -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$Ninja" "-DCMAKE_TOOLCHAIN_FILE=$Ndk/build/cmake/android.toolchain.cmake" "-DANDROID_ABI=$abi" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_AVX=OFF -DGGML_AVX2=OFF -DGGML_FMA=OFF -DGGML_F16C=OFF -DLLAMA_CURL=OFF -DLLAMA_BUILD_TESTS=OFF
    if($LASTEXITCODE){throw "CMake configuration failed for $abi"}
    & $CMake --build $build --target llama-simple -j 4
    if($LASTEXITCODE){throw "Compilation failed for $abi"}
    Copy-Item "$build/bin/llama-simple" "app/src/main/jniLibs/$abi/libpyda_ai.so"
}
