# Starts the packed program, takes a picture of its window, and closes it: try.ps1 FOLDER
param([Parameter(Mandatory)] [string] $Folder)
$ErrorActionPreference = 'Stop'
$here = (Get-Location).Path
$Folder = (Resolve-Path $Folder).Path
# A home of its own, so that no plot of somebody's is touched.
$env:APPDATA = $env:USERPROFILE = Join-Path $here 'home'
New-Item -ItemType Directory -Force $env:APPDATA | Out-Null
Add-Type -AssemblyName System.Drawing
Add-Type -Name User -Namespace Native -MemberDefinition @'
[DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern IntPtr FindWindowW(string kind, string title);
[DllImport("user32.dll")] public static extern bool PostMessageW(IntPtr window, uint message, IntPtr a, IntPtr b);
[DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr window, IntPtr to, uint how);
[DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr window, [In, Out] int[] rect);
'@

$program = Start-Process (Join-Path $Folder 'nlipse.exe') -PassThru
$null = $program.Handle  # or its exit code cannot be asked for later
try {
    $window = [IntPtr]::Zero
    for ($i = 0; $i -lt 60 -and $window -eq [IntPtr]::Zero -and -not $program.HasExited; $i++) { Start-Sleep -Milliseconds 500; $window = [Native.User]::FindWindowW('BloodUiWindowClass', 'nLipse') }
    if ($program.HasExited) { throw "It ended by itself with $($program.ExitCode)" }
    if ($window -eq [IntPtr]::Zero) { throw 'There is no window' }
    Start-Sleep 5

    # Whatever it uses belongs to Windows.
    $program.Refresh()
    $strange = $program.Modules.FileName | Where-Object { $_ -ne (Join-Path $Folder 'nlipse.exe') -and -not $_.StartsWith("$env:SystemRoot\", 'OrdinalIgnoreCase') }

    $rect = [int[]]::new(4)
    $null = [Native.User]::GetWindowRect($window, $rect)
    $picture = [Drawing.Bitmap]::new($rect[2] - $rect[0], $rect[3] - $rect[1])
    $canvas = [Drawing.Graphics]::FromImage($picture)
    $to = $canvas.GetHdc()
    $drawn = [Native.User]::PrintWindow($window, $to, 2)
    $canvas.ReleaseHdc($to)
    $picture.Save((Join-Path $here 'window.png'))
    # An empty or black window has very few colours.
    $colours = [Collections.Generic.HashSet[int]]::new()
    for ($x = 5; $x -lt $picture.Width; $x += 40) { for ($y = 5; $y -lt $picture.Height; $y += 40) { $null = $colours.Add($picture.GetPixel($x, $y).ToArgb()) } }
    if (-not $drawn -or $colours.Count -lt 20) { throw "The window shows nothing: $($colours.Count) colours" }

    $null = [Native.User]::PostMessageW($window, 0x10, [IntPtr]::Zero, [IntPtr]::Zero)
    if (-not $program.WaitForExit(20000)) { throw 'It does not close' }
    if ($program.ExitCode -ne 0) { throw "It ended with $($program.ExitCode)" }
    if (-not (Select-String -Quiet 'curveType=LIPSE' (Join-Path $env:APPDATA 'nLipse\session.properties'))) { throw 'It did not keep its plot' }
    "A window of $($picture.Width) x $($picture.Height) pixels with $($colours.Count) colours in some places of it, closed cleanly. Files in use that do not belong to Windows: $(if ($strange) { $strange -join ', ' } else { 'none' })"
} finally {
    if (-not $program.HasExited) { $program.Kill() }
}
