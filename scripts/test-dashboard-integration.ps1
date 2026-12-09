[CmdletBinding()]
param(
    [switch]$ReportOnly
)

$ErrorActionPreference = "Stop"

Set-StrictMode -Version Latest

# ============================================================
# 1. CONFIGURACAO
# ============================================================

$root = [System.IO.Path]::GetFullPath(
    (Split-Path -Parent $PSScriptRoot)
)

$gradle = Join-Path $root "gradlew.bat"

$buildRoot = Join-Path $root "build"

$resultsDirectory = Join-Path `
    $buildRoot "test-results\test"

$htmlDirectory = Join-Path `
    $buildRoot "reports\tests\test"

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss-fff"

$reportDirectory = Join-Path `
    $root "reports\dashboard-final\$timestamp"

$robocopy = Get-Command `
    "robocopy.exe" `
    -ErrorAction Stop

$robocopyPath = $robocopy.Source

$allowedCleanupDirectories = @(

    [System.IO.Path]::GetFullPath(
        $resultsDirectory
    )

    [System.IO.Path]::GetFullPath(
        $htmlDirectory
    )
)

$evidenceErrors = New-Object `
    'System.Collections.Generic.List[string]'

$startedAtUtc = [DateTime]::UtcNow

$gradleExitCode = $null

# ============================================================
# 2. INVENTARIO DE TESTES
# ============================================================

$expected = [ordered]@{

    # F5.1 e F5.2 - Dashboard operacional

    DashboardPeriodTest = 9
    BookingStatusSummaryTest = 8
    OperationalDashboardApplicationServiceTest = 8
    DashboardGranularityTest = 8
    BookingTrendTest = 8
    BookingTrendApplicationServiceTest = 10
    OccupancyMetricsTest = 11
    OccupancyIntervalPolicyTest = 14
    OccupancyDashboardApplicationServiceTest = 11
    DashboardSecurityIntegrationTest = 24
    OperationalDashboardIntegrationTest = 12
    BookingTrendIntegrationTest = 11
    OccupancyDashboardIntegrationTest = 14

    # F5.3 e F5.4 - Financeiro e desempenho

    DashboardExtendedSecurityIntegrationTest = 10
    DashboardExtendedValidationIntegrationTest = 10
    PerformanceItemTest = 8
    CustomerPerformanceSummaryTest = 9
    BookingDemandItemTest = 5
    PerformanceDashboardApplicationServiceTest = 10

    FinancialDashboardDataIntegrationTest = 14
    PerformanceDashboardDataIntegrationTest = 18

    # Receita - total conjunto de 30 testes

    RevenueMetricsTest = $null
    RevenuePerformanceIntegrationTest = $null

    # F5.5 - Relatorios

    ReportPeriodTest = 6
    ReportPaginationTest = 6
    CsvCellEncoderTest = 16
    FinancialReportItemTest = 6
    ReportIntegrationTest = 24

    # F5.6 - Testes complementares

    ReportApplicationServiceTest = 10
    FinancialReconciliationIntegrationTest = 8
    ReportSecurityHardeningIntegrationTest = 8
}

$expectedSuiteCount = $expected.Count

$expectedVariableTestCount = 30

$fixedTestCount = 0

foreach ($value in $expected.Values) {

    if ($null -ne $value) {

        $fixedTestCount += [int]$value
    }
}

$expectedTestCount = `
    $fixedTestCount + $expectedVariableTestCount

# ============================================================
# 3. FUNCOES DE SEGURANCA
# ============================================================

function Assert-NoReparsePoint {

    param(
        [Parameter(Mandatory)]
        [string]$Path
    )

    $current = [System.IO.Path]::GetFullPath(
        $Path
    )

    while (-not [string]::IsNullOrWhiteSpace(
        $current
    )) {

        if (Test-Path -LiteralPath $current) {

            $item = Get-Item `
                -LiteralPath $current `
                -Force `
                -ErrorAction Stop

            $isReparsePoint = (

                ($item.Attributes -band
                    [System.IO.FileAttributes]::ReparsePoint) `
                    -ne 0
            )

            if ($isReparsePoint) {

                throw (
                    "Reparse point nao permitido: " +
                    $current
                )
            }
        }

        $parent = [System.IO.Path]::GetDirectoryName(
            $current
        )

        if (
            [string]::IsNullOrWhiteSpace($parent) -or
            $parent -eq $current
        ) {

            break
        }

        $current = $parent
    }
}

function Assert-AllowedCleanupPath {

    param(
        [Parameter(Mandatory)]
        [string]$Path
    )

    $target = [System.IO.Path]::GetFullPath(
        $Path
    )

    $allowed = $false

    foreach ($candidate in $allowedCleanupDirectories) {

        if ([string]::Equals(
            $target,
            $candidate,
            [System.StringComparison]::OrdinalIgnoreCase
        )) {

            $allowed = $true

            break
        }
    }

    if (-not $allowed) {

        throw (
            "Limpeza nao autorizada para: " +
            $target
        )
    }

    Assert-NoReparsePoint -Path $target
}

# ============================================================
# 4. EXECUCAO CONTROLADA DO ROBOCOPY
# ============================================================

function Invoke-SafeRobocopy {

    param(
        [Parameter(Mandatory)]
        [string[]]$Arguments
    )

    $previousPreference = $ErrorActionPreference

    $exitCode = $null

    try {

        $ErrorActionPreference = "Continue"

        & $robocopyPath @Arguments 2>&1 |
            ForEach-Object {
                $_.ToString()
            } |
            Out-Host

        $exitCode = $LASTEXITCODE

    } finally {

        $ErrorActionPreference = $previousPreference
    }

    if ($null -eq $exitCode) {

        throw "Robocopy nao retornou um codigo de saida."
    }

    if ($exitCode -ge 8) {

        throw (
            "Robocopy falhou. ExitCode: " +
            $exitCode
        )
    }

    return [int]$exitCode
}

# ============================================================
# 5. LIMPEZA SEGURA DOS RELATORIOS
# ============================================================

function Remove-GeneratedDirectory {

    param(
        [Parameter(Mandatory)]
        [string]$Path
    )

    $target = [System.IO.Path]::GetFullPath(
        $Path
    )

    Assert-AllowedCleanupPath -Path $target

    if (-not (
        Test-Path -LiteralPath $target
    )) {

        Write-Host "[OK] Diretorio inexistente: $target"

        return
    }

    if (-not (
        Test-Path `
            -LiteralPath $target `
            -PathType Container
    )) {

        throw "Destino nao e um diretorio: $target"
    }

    # Diretorio temporario exclusivo e vazio.

    $emptyDirectory = Join-Path `
        ([System.IO.Path]::GetTempPath()) `
        (
            "spaflow-empty-" +
            [Guid]::NewGuid().ToString("N")
        )

    New-Item `
        -ItemType Directory `
        -Path $emptyDirectory `
        -ErrorAction Stop | Out-Null

    try {

        Assert-NoReparsePoint `
            -Path $emptyDirectory

        $sourceItems = @(

            Get-ChildItem `
                -LiteralPath $emptyDirectory `
                -Force `
                -ErrorAction Stop
        )

        if ($sourceItems.Count -ne 0) {

            throw "Diretorio temporario nao esta vazio."
        }

        # Confirma novamente o destino antes do /MIR.

        Assert-AllowedCleanupPath `
            -Path $target

        $cleanupLogName = if (
            [string]::Equals(
                $target,
                $resultsDirectory,
                [System.StringComparison]::OrdinalIgnoreCase
            )
        ) {

            "cleanup-junit.log"

        } else {

            "cleanup-html.log"
        }

        $cleanupLog = Join-Path `
            $reportDirectory `
            $cleanupLogName

        Write-Host ""
        Write-Host "Limpando: $target"

        # /MIR com origem vazia remove os arquivos
        # existentes exclusivamente no destino autorizado.
        #
        # /XJ exclui junction points.
        # /SL evita seguir links simbolicos.
        #
        # Nao utilizar /256, pois desabilita o suporte
        # do Robocopy a caminhos extensos.

        $arguments = @(

            $emptyDirectory
            $target
            "/MIR"
            "/XJ"
            "/SL"
            "/R:2"
            "/W:1"
            "/NP"
            "/NFL"
            "/NDL"
            "/LOG:$cleanupLog"
        )

        $exitCode = Invoke-SafeRobocopy `
            -Arguments $arguments

        Write-Host "Robocopy ExitCode: $exitCode"

        # Confirma que nao restaram arquivos.

        $remainingItems = @(

            Get-ChildItem `
                -LiteralPath $target `
                -Force `
                -ErrorAction Stop
        )

        if ($remainingItems.Count -gt 0) {

            throw (
                "Limpeza incompleta. Restaram " +
                $remainingItems.Count +
                " itens em: " +
                $target
            )
        }

        # O diretorio agora esta vazio.
        # Nao utilizar Remove-Item -Recurse.

        [System.IO.Directory]::Delete(
            $target,
            $false
        )

        if (Test-Path -LiteralPath $target) {

            throw "Diretorio nao removido: $target"
        }

        Write-Host `
            "[OK] Limpeza concluida." `
            -ForegroundColor Green

    } finally {

        if (
            Test-Path -LiteralPath $emptyDirectory
        ) {

            try {

                # Remocao nao recursiva.

                [System.IO.Directory]::Delete(
                    $emptyDirectory,
                    $false
                )

            } catch {

                Write-Warning (
                    "Nao foi possivel remover o " +
                    "diretorio temporario: " +
                    $emptyDirectory
                )
            }
        }
    }
}

# ============================================================
# 6. ARQUIVAMENTO DAS EVIDENCIAS
# ============================================================

function Copy-EvidenceDirectory {

    param(
        [Parameter(Mandatory)]
        [string]$Source,

        [Parameter(Mandatory)]
        [string]$Destination,

        [Parameter(Mandatory)]
        [string]$LogFile
    )

    if (-not (
        Test-Path `
            -LiteralPath $Source `
            -PathType Container
    )) {

        throw (
            "Diretorio de evidencia inexistente: " +
            $Source
        )
    }

    Assert-NoReparsePoint -Path $Source

    Assert-NoReparsePoint -Path $Destination

    New-Item `
        -ItemType Directory `
        -Path $Destination `
        -Force | Out-Null

    $arguments = @(

        $Source
        $Destination
        "/E"
        "/R:2"
        "/W:1"
        "/XJ"
        "/SL"
        "/COPY:DAT"
        "/DCOPY:DAT"
        "/NP"
        "/NFL"
        "/NDL"
        "/LOG:$LogFile"
    )

    $exitCode = Invoke-SafeRobocopy `
        -Arguments $arguments

    Write-Host (
        "Evidencia arquivada. Robocopy ExitCode: " +
        $exitCode
    )
}

# ============================================================
# 7. INICIALIZACAO
# ============================================================

Assert-NoReparsePoint `
    -Path $reportDirectory

New-Item `
    -ItemType Directory `
    -Path $reportDirectory `
    -Force | Out-Null

Write-Host ""

Write-Host "========================================"
Write-Host " SPAFLOW - REGRESSAO DASHBOARD E REPORT"
Write-Host " SCRIPT VERSION: 3"
Write-Host "========================================"

Write-Host "Suites esperadas : $expectedSuiteCount"
Write-Host "Testes esperados : $expectedTestCount"
Write-Host "ReportOnly       : $ReportOnly"

Write-Host ""

Push-Location $root

try {

    # ========================================================
    # 8. EXECUCAO GRADLE
    # ========================================================

    if (-not $ReportOnly) {

        if (-not (
            Test-Path -LiteralPath $gradle
        )) {

            throw "Gradle Wrapper nao encontrado."
        }

        Write-Host "Limpando resultados anteriores..."

        Remove-GeneratedDirectory `
            -Path $resultsDirectory

        Remove-GeneratedDirectory `
            -Path $htmlDirectory

        $gradleArguments = @(

            "compileJava"
            "compileTestJava"
            "test"

            "--tests"
            "com.spaflow.dashboard.*"

            "--tests"
            "com.spaflow.report.*"

            "--no-build-cache"
            "--rerun-tasks"
            "--no-parallel"
            "--max-workers=1"
            "--console=plain"
            "--stacktrace"
        )

        $gradleLog = Join-Path `
            $reportDirectory "gradle.log"

        $startedAtUtc = [DateTime]::UtcNow

        $previousPreference = $ErrorActionPreference

        try {

            $ErrorActionPreference = "Continue"

            & $gradle @gradleArguments 2>&1 |
                ForEach-Object {
                    $_.ToString()
                } |
                Tee-Object -FilePath $gradleLog |
                Out-Host

            $gradleExitCode = $LASTEXITCODE

        } finally {

            $ErrorActionPreference = $previousPreference
        }
    }

    # ========================================================
    # 9. INVENTARIO DOS XML
    # ========================================================

    $allXmlFiles = @()

    if (
        Test-Path -LiteralPath $resultsDirectory
    ) {

        $allXmlFiles = @(

            Get-ChildItem `
                -LiteralPath $resultsDirectory `
                -Filter "TEST-*.xml" `
                -File
        )

    } else {

        Write-Warning `
            "Diretorio de resultados JUnit inexistente."
    }

    $matchedFiles = @()

    $rows = @()

    $missingSuites = 0

    $duplicateSuites = 0

    $staleSuites = 0

    $invalidXmlSuites = 0

    $variableTests = 0

    foreach ($suiteName in $expected.Keys) {

        $expectedCount = $expected[$suiteName]

        $matches = @(

            $allXmlFiles | Where-Object {

                (
                    $_.Name.StartsWith(
                        "TEST-com.spaflow.dashboard."
                    ) -or
                    $_.Name.StartsWith(
                        "TEST-com.spaflow.report."
                    )
                ) -and

                $_.Name.EndsWith(
                    ".$suiteName.xml"
                )
            }
        )

        $tests = 0

        $passed = 0

        $failures = 0

        $errors = 0

        $skipped = 0

        $fresh = $false

        $approved = $false

        $reason = "UNKNOWN"

        if ($matches.Count -eq 0) {

            $missingSuites++

            $reason = "MISSING"

        } elseif ($matches.Count -gt 1) {

            $duplicateSuites++

            $matchedFiles += $matches.FullName

            $reason = "DUPLICATE"

        } else {

            $file = $matches[0]

            $matchedFiles += $file.FullName

            try {

                [xml]$xml = Get-Content `
                    -LiteralPath $file.FullName `
                    -Raw

                $suite = $xml.testsuite

                if ($null -eq $suite) {

                    throw "Elemento testsuite inexistente."
                }

                $tests = [int]$suite.tests

                $failures = [int]$suite.failures

                $errors = [int]$suite.errors

                $skipped = [int]$suite.skipped

                $passed = $tests `
                    - $failures `
                    - $errors `
                    - $skipped

                if (
                    $tests -lt 0 -or
                    $failures -lt 0 -or
                    $errors -lt 0 -or
                    $skipped -lt 0 -or
                    $passed -lt 0
                ) {

                    throw "Contadores JUnit invalidos."
                }

                $fresh = (

                    $file.LastWriteTimeUtc -ge
                    $startedAtUtc
                )

                if (
                    -not $ReportOnly -and
                    -not $fresh
                ) {

                    $staleSuites++
                }

                if ($null -eq $expectedCount) {

                    $variableTests += $tests

                    $countMatches = (
                        $tests -gt 0
                    )

                } else {

                    $countMatches = (
                        $tests -eq $expectedCount
                    )
                }

                $approved = (

                    $tests -gt 0 -and

                    $countMatches -and

                    $failures -eq 0 -and

                    $errors -eq 0 -and

                    $skipped -eq 0 -and

                    $passed -eq $tests -and

                    ($ReportOnly -or $fresh)
                )

                $reason = if ($approved) {

                    "OK"

                } else {

                    "FAILED_OR_INCONSISTENT"
                }

            } catch {

                $invalidXmlSuites++

                $approved = $false

                $reason = "INVALID_XML"

                Write-Warning (
                    "XML invalido em ${suiteName}: " +
                    $_.Exception.Message
                )
            }
        }

        $rows += [PSCustomObject]@{

            Suite = $suiteName

            Expected = $expectedCount

            Tests = $tests

            Passed = $passed

            Failures = $failures

            Errors = $errors

            Skipped = $skipped

            Fresh = $fresh

            Approved = $approved

            Reason = $reason
        }
    }

    # ========================================================
    # 10. CONSOLIDACAO DOS RESULTADOS
    # ========================================================

    $unexpectedFiles = @(

        $allXmlFiles | Where-Object {

            $_.FullName -notin $matchedFiles
        }
    )

    $executedSuites = @(

        $rows | Where-Object {

            $_.Tests -gt 0
        }
    ).Count

    $approvedSuites = @(

        $rows | Where-Object {

            $_.Approved
        }
    ).Count

    $totalTests = (
        $rows | Measure-Object Tests -Sum
    ).Sum

    $totalPassed = (
        $rows | Measure-Object Passed -Sum
    ).Sum

    $totalFailures = (
        $rows | Measure-Object Failures -Sum
    ).Sum

    $totalErrors = (
        $rows | Measure-Object Errors -Sum
    ).Sum

    $totalSkipped = (
        $rows | Measure-Object Skipped -Sum
    ).Sum

    $resultsApproved = (

        $executedSuites -eq $expectedSuiteCount -and

        $approvedSuites -eq $expectedSuiteCount -and

        $totalTests -eq $expectedTestCount -and

        $variableTests -eq $expectedVariableTestCount -and

        $totalPassed -eq $totalTests -and

        $totalFailures -eq 0 -and

        $totalErrors -eq 0 -and

        $totalSkipped -eq 0 -and

        $missingSuites -eq 0 -and

        $duplicateSuites -eq 0 -and

        $invalidXmlSuites -eq 0 -and

        $unexpectedFiles.Count -eq 0 -and

        $staleSuites -eq 0
    )

    # ========================================================
    # 11. EXPORTACAO CSV
    # ========================================================

    try {

        $rows |
            Export-Csv `
                -LiteralPath (
                    Join-Path $reportDirectory "suites.csv"
                ) `
                -NoTypeInformation `
                -Encoding UTF8

    } catch {

        $evidenceErrors.Add(
            "CSV: " + $_.Exception.Message
        )
    }

    # ========================================================
    # 12. ARQUIVAMENTO JUNIT
    # ========================================================

    try {

        $xmlDirectory = Join-Path `
            $reportDirectory "junit"

        Copy-EvidenceDirectory `
            -Source $resultsDirectory `
            -Destination $xmlDirectory `
            -LogFile (
                Join-Path $reportDirectory "copy-junit.log"
            )

        $archivedXmlFiles = @(

            Get-ChildItem `
                -LiteralPath $xmlDirectory `
                -Filter "TEST-*.xml" `
                -File
        )

        if (
            $archivedXmlFiles.Count -ne
            $allXmlFiles.Count
        ) {

            throw "Quantidade de XML arquivados divergente."
        }

        # Valida a integridade de cada XML arquivado.

        foreach ($sourceFile in $allXmlFiles) {

            $archivedPath = Join-Path `
                $xmlDirectory `
                $sourceFile.Name

            if (-not (
                Test-Path -LiteralPath $archivedPath
            )) {

                throw (
                    "XML nao arquivado: " +
                    $sourceFile.Name
                )
            }

            $sourceHash = (
                Get-FileHash `
                    -LiteralPath $sourceFile.FullName `
                    -Algorithm SHA256
            ).Hash

            $archivedHash = (
                Get-FileHash `
                    -LiteralPath $archivedPath `
                    -Algorithm SHA256
            ).Hash

            if ($sourceHash -ne $archivedHash) {

                throw (
                    "Hash divergente: " +
                    $sourceFile.Name
                )
            }
        }

    } catch {

        $evidenceErrors.Add(
            "JUnit: " + $_.Exception.Message
        )
    }

    # ========================================================
    # 13. ARQUIVAMENTO HTML
    # ========================================================

    try {

        $archivedHtmlDirectory = Join-Path `
            $reportDirectory "html"

        Copy-EvidenceDirectory `
            -Source $htmlDirectory `
            -Destination $archivedHtmlDirectory `
            -LogFile (
                Join-Path $reportDirectory "copy-html.log"
            )

        $htmlIndex = Join-Path `
            $archivedHtmlDirectory "index.html"

        if (-not (
            Test-Path -LiteralPath $htmlIndex
        )) {

            throw "Arquivo HTML index.html nao arquivado."
        }

    } catch {

        $evidenceErrors.Add(
            "HTML: " + $_.Exception.Message
        )
    }

    # ========================================================
    # 14. VALIDACAO DO LOG GRADLE
    # ========================================================

    if (-not $ReportOnly) {

        $gradleLog = Join-Path `
            $reportDirectory "gradle.log"

        if (-not (
            Test-Path -LiteralPath $gradleLog
        )) {

            $evidenceErrors.Add(
                "Log do Gradle inexistente."
            )
        }
    }

    # ========================================================
    # 15. RESULTADO FINAL
    # ========================================================

    $evidenceApproved = (
        $evidenceErrors.Count -eq 0
    )

    $approved = (

        -not $ReportOnly -and

        $gradleExitCode -eq 0 -and

        $resultsApproved -and

        $evidenceApproved
    )

    $summary = [PSCustomObject]@{

        ScriptVersion = 3

        Timestamp = $timestamp

        ReportOnly = [bool]$ReportOnly

        GradleExitCode = $gradleExitCode

        ExpectedSuites = $expectedSuiteCount

        ExecutedSuites = $executedSuites

        ApprovedSuites = $approvedSuites

        ExpectedTests = $expectedTestCount

        ExecutedTests = $totalTests

        PassedTests = $totalPassed

        Failures = $totalFailures

        Errors = $totalErrors

        Skipped = $totalSkipped

        MissingSuites = $missingSuites

        DuplicateSuites = $duplicateSuites

        InvalidXmlSuites = $invalidXmlSuites

        UnexpectedFiles = $unexpectedFiles.Count

        StaleSuites = $staleSuites

        ExpectedVariableTests = $expectedVariableTestCount

        ExecutedVariableTests = $variableTests

        ResultsApproved = $resultsApproved

        EvidenceApproved = $evidenceApproved

        EvidenceErrors = $evidenceErrors.Count

        Approved = $approved
    }

    # ========================================================
    # 16. EXPORTACAO JSON
    # ========================================================

    try {

        $summary |
            ConvertTo-Json -Depth 5 |
            Set-Content `
                -LiteralPath (
                    Join-Path $reportDirectory "summary.json"
                ) `
                -Encoding UTF8

    } catch {

        $evidenceErrors.Add(
            "JSON: " + $_.Exception.Message
        )

        $evidenceApproved = $false

        $approved = $false

        $summary.EvidenceApproved = $false

        $summary.EvidenceErrors = $evidenceErrors.Count

        $summary.Approved = $false
    }

    # ========================================================
    # 17. APRESENTACAO DOS RESULTADOS
    # ========================================================

    Write-Host ""

    $rows | Format-Table `
        Suite, Expected, Tests, Passed, `
        Failures, Errors, Skipped, Approved `
        -AutoSize

    Write-Host ""

    $summary | Format-List

    if ($unexpectedFiles.Count -gt 0) {

        Write-Host `
            "Arquivos inesperados:" `
            -ForegroundColor Yellow

        $unexpectedFiles |
            Select-Object Name |
            Format-Table -AutoSize
    }

    if ($evidenceErrors.Count -gt 0) {

        Write-Host ""

        Write-Host `
            "Falhas no arquivamento:" `
            -ForegroundColor Yellow

        foreach ($message in $evidenceErrors) {

            Write-Warning $message
        }
    }

    Write-Host ""

    Write-Host "Evidencias: $reportDirectory"

    # ========================================================
    # 18. CRITERIOS DE APROVACAO
    # ========================================================

    if ($ReportOnly) {

        if (-not $resultsApproved) {

            throw "Resultados existentes inconsistentes."
        }

        if (-not $evidenceApproved) {

            throw "Falha no arquivamento das evidencias."
        }

        Write-Host `
            "[OK] Inventario existente consistente." `
            -ForegroundColor Green

        Write-Host `
            "ReportOnly nao comprova uma nova execucao."

    } elseif (-not $approved) {

        if (-not $resultsApproved) {

            throw "Regressao dashboard/report reprovada."
        }

        if ($gradleExitCode -ne 0) {

            throw "Gradle retornou erro: $gradleExitCode"
        }

        if (-not $evidenceApproved) {

            throw (
                "Testes aprovados, " +
                "mas arquivamento reprovado."
            )
        }

        throw "Regressao nao aprovada."

    } else {

        Write-Host ""

        Write-Host `
            "[OK] REGRESSAO DASHBOARD E REPORT APROVADA." `
            -ForegroundColor Green
    }

} finally {

    Pop-Location
}