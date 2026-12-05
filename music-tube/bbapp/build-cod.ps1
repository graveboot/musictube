# Builds the music-tube app as an unsigned native BlackBerry COD.
#
#   .\music-tube\bbapp\build-cod.ps1 -PcHost 192.168.29.23
#
# Compiles the whole RetroTLS stack + music core + RIM shell at Java 1.4,
# shrinks with ProGuard (no optimisation), and packages with rapc.

param(
    [string]$PcHost = "192.168.29.23",
    [string]$Route = ";deviceside=true;interface=wifi",
    [bool]$Report = $true
)

$ErrorActionPreference = "Continue"
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$jdk = $env:RETROTLS_JDK
if (-not $jdk) {
    $jdk = "C:\Users\ADMIN\AppData\Local\Temp\opencode\portable-jdk\jdk-21.0.13.1+2"
    if (-not (Test-Path $jdk)) {
        $jdk = "C:\Users\ADMIN\AppData\Local\Temp\opencode\portable-jdk\jdk-21.0.13+9"
    }
}
$java = Join-Path $jdk "bin\java.exe"
$jarTool = Join-Path $jdk "bin\jar.exe"
$art = Join-Path $root "research\artifacts"
$ecj = Join-Path $art "ecj-3.33.0.jar"
$cldc = Join-Path $art "cldcapi11-2.0.4.jar"
$proguard = Join-Path $art "proguard-base-6.2.2.jar"
$sdk = Join-Path $art "bbsdk-7.1"
$rimApi = Join-Path $sdk "net_rim_api.jar"
$rapc = Join-Path $sdk "rapc.jar"
$bc = "$(Join-Path $art 'bcprov-jdk14-1.86.jar');$(Join-Path $art 'bctls-jdk14-1.86.jar');$(Join-Path $art 'bcutil-jdk14-1.86.jar')"
foreach ($f in @($java, $ecj, $cldc, $proguard, $rimApi, $rapc)) {
    if (-not (Test-Path $f)) { throw "missing $f" }
}

$here = $PSScriptRoot
$out = Join-Path $here "build"
$classes = Join-Path $out "classes"
$res = Join-Path $out "res"
$dist = Join-Path $here "dist\cod"
Remove-Item -Recurse -Force $out, $dist -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $classes, $res, $dist | Out-Null

$genDir = Join-Path $out "gen\musictube\bb"
New-Item -ItemType Directory -Force -Path $genDir | Out-Null
$gen = Join-Path $genDir "AppConfig.java"
$reportLiteral = if ($Report) { "true" } else { "false" }
@"
package musictube.bb;

final class AppConfig
{
    static final String PC = "$PcHost";
    static final boolean REPORT = $reportLiteral;

    private AppConfig()
    {
    }
}
"@ | Set-Content -Path $gen -Encoding ASCII

function Ecj($lines, $what) {
    $f = Join-Path $out "$what.args"
    Set-Content -Path $f -Value $lines -Encoding ASCII
    & $java -jar $ecj "@$f"
    if ($LASTEXITCODE -ne 0) { throw "compile failed: $what" }
}
function Sources($dir) { Get-ChildItem -Path (Join-Path $root $dir) -Filter *.java -Recurse | ForEach-Object { $_.FullName } }
$strict = @("-source", "1.4", "-target", "1.4", "-warn:none", "-bootclasspath", $cldc, "-d", $classes)
$native = @("-source", "1.4", "-target", "1.4", "-warn:none", "-bootclasspath", $rimApi, "-cp", $classes, "-d", $classes)

Write-Host "compat + BC fork..."
Ecj ($strict + (Sources "compat\src")) "compat"
Ecj ($strict + @("-cp", $classes) + (Sources "fork\src")) "fork"

Write-Host "RetroTLS + music core..."
Ecj ($strict + @("-cp", $classes) + (Sources "api\src") +
    (Sources "crypto\src") + (Sources "x509\src") + (Sources "core\src") +
    (Sources "music-tube\core\src")) "modules"

Write-Host "unit tests..."
powershell -ExecutionPolicy Bypass -File (Join-Path $root "music-tube\tests\run-tests.ps1") -Classes $classes -Jdk $jdk
if ($LASTEXITCODE -ne 0) { throw "unit tests failed" }

Write-Host "native shell (RIM + music-tube bbapp)..."
Ecj ($native + @($gen) + (Sources "music-tube\bbapp\src")) "bbapp"

Write-Host "anchors resource..."
& python (Join-Path $here "make_anchors.py") (Join-Path $art "cacert.pem") (Join-Path $res "anchors.bin")
if ($LASTEXITCODE -ne 0) { throw "anchors build failed" }
Copy-Item (Join-Path $res "anchors.bin") $classes

$icon80 = Join-Path $here "assets\icon-80.png"
$icon32 = Join-Path $here "assets\icon-32.png"
if (-not (Test-Path $icon80)) {
    & python (Join-Path $here "make_icons.py")
    if ($LASTEXITCODE -ne 0) { throw "icon build failed" }
}
Copy-Item $icon80 (Join-Path $classes "icon.png")
Copy-Item $icon80 (Join-Path $classes "icon-80.png")
Copy-Item $icon32 (Join-Path $classes "icon-32.png")
foreach ($control in @("play.png", "pause.png", "prev.png", "next.png", "stop.png", "search.png")) {
    Copy-Item (Join-Path $here "assets\$control") $classes
}

$shrunk = Join-Path $out "shrunk.jar"
$cfg = Join-Path $out "proguard.pro"
@(
    "-dontpreverify", "-dontobfuscate", "-dontnote", "-dontwarn", "-dontoptimize",
    "-keep public interface retrotls.** { *; }",
    "-injars `"$classes`"", "-outjars `"$shrunk`"", "-libraryjars `"$rimApi`"",
    "-keep public class musictube.bb.MusicTubeApp { public static void main(java.lang.String[]); }"
) | Set-Content -Path $cfg -Encoding ASCII
Write-Host "shrinking..."
& $java -jar $proguard "@$cfg" | Out-Null
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $shrunk)) { throw "ProGuard failed" }

$fixed = Join-Path $out "input.jar"
& python (Join-Path $root "tools\fork\fix_iface_refs.py") $shrunk $fixed
if ($LASTEXITCODE -ne 0) { throw "interface ref fix failed" }

$version = "0.39"
$codename = "MusicTube"
$rapcFile = Join-Path $out "$codename.rapc"
@"
MIDlet-Name: MusicTube
MIDlet-Vendor: MusicTube
MIDlet-Version: $version
MIDlet-Jar-URL: $codename.jar
MIDlet-Jar-Size: $((Get-Item $fixed).Length)
MicroEdition-Profile: MIDP-2.0
MicroEdition-Configuration: CLDC-1.1
MIDlet-1: MusicTube,icon.png,
RIM-MIDlet-Flags-1: 0
"@ | Set-Content -Path $rapcFile -Encoding ASCII

Write-Host "rapc..."
Push-Location $out
$env:PATH = "$sdk;" + $env:PATH
& $java -jar $rapc -nopreverified -verbose -nolimit -quiet -debugclass -nojar -target=java6 `
    "import=$rimApi" "codename=$codename" $rapcFile $fixed
$rc = $LASTEXITCODE
Pop-Location
if ($rc -ne 0) { throw "rapc failed ($rc)" }
if (Test-Path (Join-Path $out "$codename.csl")) { throw "rapc requires signing keys (.csl present)" }
Get-ChildItem $out -Filter "$codename.cod" | Format-Table Name, Length -AutoSize

Write-Host "extracting sibling CODs for OTA..."
python -I -c @"
import sys, zipfile, hashlib, re, os
cod, jad, dist = sys.argv[1:4]
z = zipfile.ZipFile(cod)
for n in z.namelist():
    open(os.path.join(dist, n), 'wb').write(z.read(n))
text = open(jad).read()
ok = True
for m in re.finditer(r'RIM-COD-URL(-\d+)?: (\S+)', text):
    suffix, name = m.group(1) or '', m.group(2)
    want = re.search(r'RIM-COD-SHA1' + re.escape(suffix) + r': ([0-9a-f ]+)', text).group(1).replace(' ', '')
    size = int(re.search(r'RIM-COD-Size' + re.escape(suffix) + r': (\d+)', text).group(1))
    data = open(os.path.join(dist, name), 'rb').read()
    good = hashlib.sha1(data).hexdigest() == want and len(data) == size
    ok &= good
    print('  %-24s %8d bytes  %s' % (name, len(data), 'OK' if good else 'MISMATCH'))
sys.exit(0 if ok else 1)
"@ (Join-Path $out "$codename.cod") (Join-Path $out "$codename.jad") $dist
if ($LASTEXITCODE -ne 0) { throw "sibling COD check failed" }
Copy-Item (Join-Path $out "$codename.jad") $dist

Write-Host ""
Write-Host "serve:  python music-tube\device\serve.py 8000 music-tube\bbapp\dist"
Write-Host "install: http://${PcHost}:8000/cod/$codename.jad"






















