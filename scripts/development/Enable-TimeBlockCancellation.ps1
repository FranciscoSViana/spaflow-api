param(
    [string]$ProjectRoot = (Get-Location).Path
)

$ErrorActionPreference = "Stop"

$root = (Resolve-Path -LiteralPath $ProjectRoot).Path

$utf8 = New-Object System.Text.UTF8Encoding($false)

$adapterPath = Join-Path $root `
    "src\main\java\com\spaflow\availability\adapter\out\persistence\JdbcAvailabilityRepositoryAdapter.java"

if (-not (Test-Path -LiteralPath $adapterPath)) {
    throw "Adaptador de disponibilidade nao encontrado."
}

$securityFiles = @(
    Get-ChildItem `
        (Join-Path $root "src\main\java") `
        -Recurse `
        -Filter "SecurityConfig.java" `
        -File
)

if ($securityFiles.Count -ne 1) {
    throw "SecurityConfig.java nao identificado unicamente."
}

$securityPath = $securityFiles[0].FullName

$adapter = [System.IO.File]::ReadAllText($adapterPath)

$security = [System.IO.File]::ReadAllText($securityPath)

$adapterPattern = `
    '(FROM availability_blocks\s+WHERE tenant_id = \?)(?!\s+AND cancelled_at IS NULL)'

$adapterMatches = [regex]::Matches(
    $adapter,
    $adapterPattern
)

if ($adapterMatches.Count -eq 1) {

    $adapterUpdated = [regex]::Replace(
        $adapter,
        $adapterPattern,
        '$1' + "`n                          AND cancelled_at IS NULL"
    )

} elseif (
    $adapterMatches.Count -eq 0 -and
    $adapter -match 'FROM availability_blocks\s+WHERE tenant_id = \?\s+AND cancelled_at IS NULL'
) {

    $adapterUpdated = $adapter

} else {

    throw "Consulta de bloqueios nao identificada unicamente."
}

$weeklyPath = '"/api/v1/availability/weekly-hours/*"'

$blockPath = '"/api/v1/availability/blocks/*"'

$securityUpdated = $security

if (-not $security.Contains($blockPath)) {

    $weeklyMatches = [regex]::Matches(
        $security,
        [regex]::Escape($weeklyPath)
    )

    if ($weeklyMatches.Count -lt 2) {
        throw "Matchers de expedientes nao identificados."
    }

    $securityUpdated = $security.Replace(
        $weeklyPath,
        $weeklyPath + "," + "`n                        " + $blockPath
    )

} else {

    Write-Host "Matchers de bloqueios ja presentes."
}

# Todas as validacoes ocorrem antes da gravacao.

[System.IO.File]::WriteAllText(
    $adapterPath,
    $adapterUpdated,
    $utf8
)

[System.IO.File]::WriteAllText(
    $securityPath,
    $securityUpdated,
    $utf8
)

Write-Host "[OK] Consulta de bloqueios ativos atualizada." `
    -ForegroundColor Green

Write-Host "[OK] SecurityConfig atualizado." `
    -ForegroundColor Green

Write-Host ""
Write-Host "=== MATCHERS DE BLOQUEIOS ==="

Select-String `
    -LiteralPath $securityPath `
    -Pattern ([regex]::Escape($blockPath)) `
    -Context 5, 3

Write-Host ""
Write-Host "=== REFERENCIAS SQL A BLOQUEIOS ==="

Get-ChildItem `
    (Join-Path $root "src\main\java") `
    -Recurse `
    -Filter "*.java" `
    -File |

    Select-String `
        -Pattern '(?i)\bavailability_blocks\b' |

    Select-Object Path, LineNumber, Line |

    Format-Table -AutoSize -Wrap