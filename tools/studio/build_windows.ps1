# Use a separate build venv with PyInstaller. The packaged editor never bundles torch or the model.
param(
    [string]$Python = "python",
    [string]$AudioPython = "",
    [string]$Output = (Join-Path $PSScriptRoot "../../app/build/outputs/preview")
)
$ErrorActionPreference = 'Stop'
$work = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "../../build/studio-packaging"))
$dist = [IO.Path]::GetFullPath($Output)
New-Item -Path $work, $dist -ItemType Directory -Force | Out-Null
$assets = @()
$samplePack = Join-Path $PSScriptRoot 'examples/rain_scene.frvoice'
if (-not (Test-Path -LiteralPath $samplePack)) {
    $samplePack = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot "../../app/src/main/assets/rain_scene.frvoice")).Path
}
if (-not $AudioPython) {
    $local = Join-Path $PSScriptRoot "../../build/local-voice/.venv/Scripts/python.exe"
    $AudioPython = if (Test-Path -LiteralPath $local) { $local } else { $Python }
}
$clips = Join-Path $work 'samples'
& $AudioPython (Join-Path $PSScriptRoot 'example_audio.py') $samplePack $clips
if ($LASTEXITCODE -ne 0) { throw 'Could not prepare the offline preview' }
$assets += @('--add-data', "$clips;samples", '--add-data', "$samplePack;examples")
$parser = Join-Path $PSScriptRoot 'reader/build/reader'
if (-not (Test-Path -LiteralPath (Join-Path $parser 'studio-reader.jar'))) {
    throw 'Run gradlew.bat :studio-reader:installReader first.'
}
$assets += @('--add-data', "$parser;reader")
foreach ($name in 'render.py','rain.py','requirements.txt','windows_ocr.ps1','examples/rain_scene.json','examples/rain_scene.txt') {
    $source = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot $name)).Path
    $directory = if ($name.StartsWith('examples/')) { 'examples' } else { '.' }
    $assets += @('--add-data', "$source;$directory")
}
& $Python -m PyInstaller --noconfirm --clean --windowed --onefile --name FullReader-Studio `
    --distpath $dist --specpath $work --workpath (Join-Path $work 'temp') `
    --exclude-module torch --exclude-module qwen_tts --exclude-module scipy --exclude-module numpy `
    --exclude-module soundfile --exclude-module pyloudnorm @assets (Join-Path $PSScriptRoot 'studio.py')
if ($LASTEXITCODE -ne 0) { throw "PyInstaller failed with exit code $LASTEXITCODE" }
