param(
    [Parameter(Mandatory = $true)]
    [string[]]$SoPaths
)

$ErrorActionPreference = "Stop"
$pageSize = 16384

foreach ($path in $SoPaths) {
    if (-not (Test-Path $path)) {
        throw "File not found: $path"
    }
    $bytes = [System.IO.File]::ReadAllBytes($path)
    if ($bytes.Length -lt 64 -or $bytes[0] -ne 0x7F -or $bytes[1] -ne 0x45 -or $bytes[2] -ne 0x4C -or $bytes[3] -ne 0x46) {
        throw "Not a valid ELF file: $path"
    }
    $eiClass = $bytes[4]
    if ($eiClass -ne 2) {
        throw "Only ELF64 is supported by this checker (eiClass=$eiClass): $path"
    }

    $ePhoff = [BitConverter]::ToUInt64($bytes, 32)
    $ePhentsize = [BitConverter]::ToUInt16($bytes, 54)
    $ePhnum = [BitConverter]::ToUInt16($bytes, 56)

    $loadCount = 0
    $failed = $false

    Write-Host "Checking ELF64 alignment: $path (phnum=$ePhnum)" -ForegroundColor Cyan
    for ($i = 0; $i -lt $ePhnum; $i++) {
        $off = [int]($ePhoff + ($i * $ePhentsize))
        $pType = [BitConverter]::ToUInt32($bytes, $off)
        if ($pType -eq 1) { # PT_LOAD
            $loadCount++
            $pOffset = [BitConverter]::ToUInt64($bytes, $off + 8)
            $pVaddr = [BitConverter]::ToUInt64($bytes, $off + 16)
            $pAlign = [BitConverter]::ToUInt64($bytes, $off + 48)
            $remOff = $pOffset % $pageSize
            $remVaddr = $pVaddr % $pageSize
            $alignOk = ($pAlign -ge $pageSize) -and (($pAlign % $pageSize) -eq 0)
            $congOk = ($remOff -eq $remVaddr)
            if ($alignOk -and $congOk) {
                Write-Host ("  [OK]   PT_LOAD #{0}: offset=0x{1:X} vaddr=0x{2:X} align=0x{3:X} ({4})" -f $loadCount, $pOffset, $pVaddr, $pAlign, $pAlign) -ForegroundColor Green
            } else {
                Write-Host ("  [FAIL] PT_LOAD #{0}: offset=0x{1:X} vaddr=0x{2:X} align=0x{3:X} ({4}) remOff={5} remVaddr={6}" -f $loadCount, $pOffset, $pVaddr, $pAlign, $pAlign, $remOff, $remVaddr) -ForegroundColor Red
                $failed = $true
            }
        }
    }

    if ($loadCount -eq 0) {
        throw "No PT_LOAD segments found in $path"
    }
    if ($failed) {
        throw "16 KiB ELF alignment check FAILED for $path"
    }
    Write-Host "PASS: $path ($loadCount PT_LOAD segments aligned to 16 KiB)" -ForegroundColor Green
}
