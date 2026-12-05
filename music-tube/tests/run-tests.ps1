# Compiles and runs the off-device test suite against the classes produced by
# build-cod.ps1. Exits non-zero when any test fails, so a build cannot ship a
# regression in the tested logic.
param(
    [Parameter(Mandatory=$true)][string]$Classes,
    [Parameter(Mandatory=$true)][string]$Jdk
)

$ErrorActionPreference = "Stop"
$here = $PSScriptRoot
$out = Join-Path $here "build"
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $out | Out-Null

$javac = Join-Path $Jdk "bin\javac.exe"
$java = Join-Path $Jdk "bin\java.exe"
if (-not (Test-Path $javac)) { throw "missing $javac" }
if (-not (Test-Path $java)) { throw "missing $java" }

$sources = Get-ChildItem (Join-Path $here "src") -Filter *.java -Recurse |
    ForEach-Object { $_.FullName }

& $javac -encoding UTF-8 -cp $Classes -d $out $sources
if ($LASTEXITCODE -ne 0) { throw "test compile failed" }

& $java -cp "$Classes;$out" musictube.tests.TestRunner
exit $LASTEXITCODE
