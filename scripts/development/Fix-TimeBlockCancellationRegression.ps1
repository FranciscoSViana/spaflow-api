param(
    [string]$ProjectRoot = (Get-Location).Path
)

$ErrorActionPreference = "Stop"

$root = (Resolve-Path -LiteralPath $ProjectRoot).Path

$utf8 = New-Object System.Text.UTF8Encoding($false)

$testPath = Join-Path $root `
    "src\test\java\com\spaflow\availability\adapter\in\web\TimeBlockManagementHttpIntegrationTest.java"

$dashboardPath = Join-Path $root `
    "src\main\java\com\spaflow\dashboard\adapter\out\persistence\JdbcOccupancyDashboardQueryAdapter.java"

$requiredFiles = @(
    $testPath,
    $dashboardPath
)

foreach ($file in $requiredFiles) {

    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "Arquivo nao encontrado: $file"
    }
}

$testContent = [System.IO.File]::ReadAllText(
    $testPath
)

$dashboardContent = [System.IO.File]::ReadAllText(
    $dashboardPath
)

# ============================================================
# 1. CORRIGIR ROLE DOS TESTES
# ============================================================

$oldRole = '"STAFF"'

$newRole = '"TENANT_STAFF"'

$roleMatches = [regex]::Matches(
    $testContent,
    [regex]::Escape($oldRole)
)

if ($roleMatches.Count -eq 2) {

    $testUpdated = $testContent.Replace(
        $oldRole,
        $newRole
    )

} elseif (
    $roleMatches.Count -eq 0 -and
    [regex]::Matches(
        $testContent,
        [regex]::Escape($newRole)
    ).Count -eq 2
) {

    $testUpdated = $testContent

    Write-Host "Role dos testes ja corrigida."

} else {

    throw (
        "Quantidade inesperada de roles STAFF: " +
        $roleMatches.Count
    )
}

# ============================================================
# 2. EXCLUIR BLOQUEIOS CANCELADOS DO DASHBOARD
# ============================================================

$dashboardPattern = `
    '(FROM availability_blocks b\s+WHERE b\.tenant_id = :tenantId)(?!\s+AND b\.cancelled_at IS NULL)'

$dashboardMatches = [regex]::Matches(
    $dashboardContent,
    $dashboardPattern
)

if ($dashboardMatches.Count -eq 1) {

    $dashboardUpdated = [regex]::Replace(
        $dashboardContent,
        $dashboardPattern,
        '$1' + "`n              AND b.cancelled_at IS NULL"
    )

} elseif (
    $dashboardMatches.Count -eq 0 -and
    $dashboardContent -match 'FROM availability_blocks b\s+WHERE b\.tenant_id = :tenantId\s+AND b\.cancelled_at IS NULL'
) {

    $dashboardUpdated = $dashboardContent

    Write-Host "Consulta do dashboard ja corrigida."

} else {

    throw "Consulta de bloqueios do dashboard nao identificada."
}

# ============================================================
# 3. GRAVAR SOMENTE APOS VALIDAR AS DUAS ALTERACOES
# ============================================================

[System.IO.File]::WriteAllText(
    $testPath,
    $testUpdated,
    $utf8
)

[System.IO.File]::WriteAllText(
    $dashboardPath,
    $dashboardUpdated,
    $utf8
)

Write-Host ""
Write-Host "[OK] Role TENANT_STAFF corrigida." `
    -ForegroundColor Green

Write-Host "[OK] Dashboard exclui bloqueios cancelados." `
    -ForegroundColor Green

# ============================================================
# 4. VALIDACAO DAS ALTERACOES
# ============================================================

Write-Host ""
Write-Host "=== ROLE DOS TESTES ===" `
    -ForegroundColor Cyan

Select-String `
    -LiteralPath $testPath `
    -Pattern '"TENANT_STAFF"' |
    Select-Object LineNumber, Line |
    Format-Table -AutoSize

Write-Host ""
Write-Host "=== CONSULTA DO DASHBOARD ===" `
    -ForegroundColor Cyan

Select-String `
    -LiteralPath $dashboardPath `
    -Pattern 'FROM availability_blocks b' `
    -Context 0, 5

Write-Host ""
Write-Host "=== CONSULTAS DE BLOQUEIOS ===" `
    -ForegroundColor Cyan

Get-ChildItem `
    (Join-Path $root "src\main\java") `
    -Recurse `
    -Filter "*.java" `
    -File |
    Select-String `
        -Pattern '(?i)\bFROM\s+availability_blocks\b' `
        -Context 0, 5 |
    ForEach-Object {

        $relativePath = [System.IO.Path]::GetRelativePath(
            $root,
            $_.Path
        )

        Write-Host ""
        Write-Host "${relativePath}:$($_.LineNumber)"
        Write-Host $_.Line.Trim()

        foreach ($line in $_.Context.PostContext) {
            Write-Host $line.Trim()
        }
    }

Write-Host ""
Write-Host "CORRECOES CONCLUIDAS." `
    -ForegroundColor Green