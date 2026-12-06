# Launches the Windows desktop app with a Windows JDK 17 and a project-local Maven.
[CmdletBinding()]
param(
    [switch]$Diagnostics,
    [ValidateSet('system', 'light', 'dark')][string]$Theme = 'system',
    [switch]$PrepareOnly,
    [switch]$Verify
)

$ErrorActionPreference = 'Stop'
if ($PrepareOnly -and $Verify) {
    throw 'Choose either -PrepareOnly or -Verify.'
}
$ProgressPreference = 'SilentlyContinue'
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'Use run-windows.cmd from Windows PowerShell to launch the native Windows app.'
}
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$toolDirectory = Join-Path $PSScriptRoot '.tools\windows'
New-Item -ItemType Directory -Force -Path $toolDirectory | Out-Null

function Test-WindowsJdk17([string]$Candidate) {
    if ([string]::IsNullOrWhiteSpace($Candidate)) { return $false }
    $compiler = Join-Path $Candidate 'bin\javac.exe'
    $release = Join-Path $Candidate 'release'
    return (Test-Path -LiteralPath $compiler) -and (Test-Path -LiteralPath $release) -and
        [bool](Select-String -LiteralPath $release -Pattern '^JAVA_VERSION="17(?:\.|"|-)')
}

function Expand-VerifiedDownload([string]$Uri, [string]$Checksum, [string]$Algorithm,
                                 [string]$Archive, [string]$Destination) {
    if (!(Test-Path -LiteralPath $Archive) -or
        (Get-FileHash -LiteralPath $Archive -Algorithm $Algorithm).Hash -ine $Checksum) {
        Write-Host ('Downloading ' + [IO.Path]::GetFileName($Archive) + ' ...')
        $partialArchive = $Archive + '.download'
        $curl = Get-Command curl.exe -ErrorAction SilentlyContinue
        if ($curl) {
            & $curl.Source --fail --location --silent --show-error --retry 2 --connect-timeout 20 --max-time 600 --output $partialArchive $Uri
            if ($LASTEXITCODE -ne 0) { throw "Download failed for $Uri" }
        } else {
            Invoke-WebRequest -UseBasicParsing -TimeoutSec 300 -Uri $Uri -OutFile $partialArchive
        }
        if ((Get-FileHash -LiteralPath $partialArchive -Algorithm $Algorithm).Hash -ine $Checksum) {
            throw "Download checksum failed for $Archive."
        }
        Move-Item -LiteralPath $partialArchive -Destination $Archive -Force
    }
    Expand-Archive -LiteralPath $Archive -DestinationPath $Destination -Force
}

$jdkCandidates = @($env:JAVA_HOME)
$compilerCommand = Get-Command javac.exe -ErrorAction SilentlyContinue
if ($compilerCommand) {
    $jdkCandidates += Split-Path (Split-Path $compilerCommand.Source -Parent) -Parent
}
foreach ($directory in @(
    (Join-Path $env:ProgramFiles 'Eclipse Adoptium'),
    (Join-Path $env:ProgramFiles 'Microsoft'),
    (Join-Path $env:ProgramFiles 'Java'),
    (Join-Path $toolDirectory 'jdk17')
)) {
    if (Test-Path -LiteralPath $directory) {
        $jdkCandidates += @(Get-ChildItem -LiteralPath $directory -Directory | Select-Object -ExpandProperty FullName)
    }
}
$jdkPath = $jdkCandidates | Where-Object { Test-WindowsJdk17 $_ } | Select-Object -First 1
if (!$jdkPath) {
    Write-Host 'Preparing a Windows JDK 17 for this project (first launch only)...'
    $assets = Invoke-RestMethod -TimeoutSec 60 -Uri 'https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse'
    $package = ($assets | Select-Object -First 1).binary.package
    if (!$package.link -or !$package.checksum) { throw 'No Windows JDK 17 package was returned by Adoptium.' }
    $jdkDirectory = Join-Path $toolDirectory 'jdk17'
    Expand-VerifiedDownload $package.link $package.checksum 'SHA256' `
        (Join-Path $toolDirectory $package.name) $jdkDirectory
    $jdkPath = Get-ChildItem -LiteralPath $jdkDirectory -Directory |
        Select-Object -ExpandProperty FullName | Where-Object { Test-WindowsJdk17 $_ } | Select-Object -First 1
    if (!$jdkPath) { throw 'The downloaded JDK does not contain a Windows Java 17 compiler.' }
}

$mavenVersion = '3.9.11'
$mavenDirectory = Join-Path $toolDirectory ('apache-maven-' + $mavenVersion)
$mavenCommand = Join-Path $mavenDirectory 'bin\mvn.cmd'
if (!(Test-Path -LiteralPath $mavenCommand)) {
    $mavenArchive = 'apache-maven-' + $mavenVersion + '-bin.zip'
    $mavenUri = 'https://archive.apache.org/dist/maven/maven-3/' + $mavenVersion + '/binaries/' + $mavenArchive
    $checksumText = [string](Invoke-RestMethod -TimeoutSec 60 -Uri ($mavenUri + '.sha512'))
    $checksum = [regex]::Match($checksumText, '[a-fA-F0-9]{128}').Value
    if (!$checksum) { throw 'Apache Maven did not provide a valid SHA-512 checksum.' }
    Expand-VerifiedDownload $mavenUri $checksum 'SHA512' (Join-Path $toolDirectory $mavenArchive) $toolDirectory
}

Write-Host ('Windows JDK: ' + $jdkPath)
Write-Host ('Windows Maven: ' + $mavenCommand)
if ($PrepareOnly) {
    Write-Host 'Windows tools are ready. Run .\run-windows.cmd -Diagnostics to open the app.'
    exit 0
}

# These settings affect this launch only; they do not change the user's global PATH/JAVA_HOME.
$repositoryArgument = '-Dmaven.repo.local=' + (Join-Path $toolDirectory 'repository')
$previousJavaHome = $env:JAVA_HOME
$previousPath = $env:PATH
$mavenExit = 1
try {
    $env:JAVA_HOME = $jdkPath
    $env:PATH = (Join-Path $jdkPath 'bin') + ';' + $previousPath
    $verbose = if ($Diagnostics) { 'true' } else { 'false' }
    Push-Location $PSScriptRoot
    try {
        if ($Verify) {
            & $mavenCommand $repositoryArgument '-B' 'clean' 'verify'
        } else {
            & $mavenCommand $repositoryArgument ('-Dprism.verbose=' + $verbose) ('-Dworkbench.theme=' + $Theme) 'javafx:run'
        }
        $mavenExit = $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    $env:JAVA_HOME = $previousJavaHome
    $env:PATH = $previousPath
}
exit $mavenExit
