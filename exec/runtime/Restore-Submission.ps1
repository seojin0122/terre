# Windows PowerShell 5.1+ / PowerShell 7. Requires Python 3.12 and Docker Compose.
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$SourceDir,
    [Parameter(Mandatory = $true)][string]$EnvFile,
    [Parameter(Mandatory = $true)][string]$ProjectName,
    [string]$DumpFile,
    [string]$DemoAccessFile,
    [switch]$ReuseImages,
    [switch]$PreflightOnly
)
$ErrorActionPreference = 'Stop'
$pythonCommand = Get-Command python -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $pythonCommand) {
    $pythonCommand = Get-Command python3 -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
}
if (-not $pythonCommand) { throw 'Python 3.12 is required; install it before using this script.' }
$runnerArguments = @(
    (Join-Path $PSScriptRoot 'restore_submission.py'),
    '--source-dir', $SourceDir,
    '--env-file', $EnvFile,
    '--project-name', $ProjectName
)
if ($DumpFile) { $runnerArguments += @('--dump-file', $DumpFile) }
if ($DemoAccessFile) { $runnerArguments += @('--demo-access-file', $DemoAccessFile) }
if ($ReuseImages) { $runnerArguments += '--reuse-images' }
if ($PreflightOnly) { $runnerArguments += '--preflight-only' }
& $pythonCommand.Source @runnerArguments
if ($LASTEXITCODE -ne 0) { throw 'Submission preflight/restore stopped. No existing project was removed.' }
