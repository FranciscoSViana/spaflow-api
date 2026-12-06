[CmdletBinding()]
param(
    [switch]$AllowSkipped
)

$ErrorActionPreference = "Stop"

# PowerShell 7: permitir tratamento explicito
# dos codigos de saida dos comandos nativos.
$PSNativeCommandUseErrorActionPreference = $false

$startedAt = Get-Date
$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()

$root = Split-Path -Parent $PSScriptRoot

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"

$runId = [Guid]::NewGuid().ToString("N").Substring(0, 8)

$reportDirectory = Join-Path `
    $root `
    "reports\regression\$timestamp-$runId"

$exitCode = 1

function Write-Section {

    param(
        [Parameter(Mandatory)]
        [string]$Title
    )

    Write-Host ""
    Write-Host ("=" * 75) -ForegroundColor Cyan
    Write-Host $Title -ForegroundColor Cyan
    Write-Host ("=" * 75) -ForegroundColor Cyan
}

function Get-TestModule {

    param(
        [Parameter(Mandatory)]
        [string]$ClassName
    )

    if ($ClassName -match '^com\.spaflow\.([^.]+)\.') {

        return $Matches[1]
    }

    return "other"
}

function Get-Total {

    param(
        [object[]]$Items,
        [string]$Property
    )

    if ($Items.Count -eq 0) {

        return 0
    }

    return [int64](
        ($Items |
            Measure-Object `
                -Property $Property `
                -Sum
        ).Sum
    )
}

Push-Location $root

try {

    New-Item `
        -ItemType Directory `
        -Path $reportDirectory `
        -Force |
        Out-Null

    # =====================================================
    # 1. VALIDACAO DO AMBIENTE
    # =====================================================

    Write-Section "SPAFLOW - VALIDACAO DO AMBIENTE"

    $wrapper = Join-Path $root "gradlew.bat"

    if (-not (Test-Path $wrapper -PathType Leaf)) {

        throw "Gradle Wrapper nao encontrado."
    }

    if (-not (Test-Path "src\main\java")) {

        throw "Diretorio de codigo principal nao encontrado."
    }

    if (-not (Test-Path "src\test\java")) {

        throw "Diretorio de testes nao encontrado."
    }

    if (-not (Get-Command java -ErrorAction SilentlyContinue)) {

        throw "Java nao encontrado no PATH."
    }

    $javaVersion = (
        & java --version |
        Out-String
    ).Trim()

    $javaExitCode = $LASTEXITCODE

    if ($javaExitCode -ne 0) {

        throw "Nao foi possivel consultar a versao do Java."
    }

    Write-Host $javaVersion

    if ($javaVersion -notmatch '(?m)^(?:openjdk|java)\s+21(?:[.\s]|$)') {

        throw "O SpaFlow requer Java 21."
    }

    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {

        throw "Docker nao encontrado."
    }

    $dockerVersion = (
        & docker version `
            --format '{{.Server.Version}}' |
        Out-String
    ).Trim()

    $dockerExitCode = $LASTEXITCODE

    if (
        $dockerExitCode -ne 0 -or
        [string]::IsNullOrWhiteSpace($dockerVersion)
    ) {

        throw "Docker Engine indisponivel. Inicie o Docker Desktop."
    }

    Write-Host ""
    Write-Host "Docker Engine: $dockerVersion" `
        -ForegroundColor Green

    $gradleVersion = (
        & $wrapper --version |
        Out-String
    ).Trim()

    $gradleVersionExitCode = $LASTEXITCODE

    if ($gradleVersionExitCode -ne 0) {

        throw "Gradle Wrapper indisponivel."
    }

    Write-Host $gradleVersion

    # =====================================================
    # 2. PROTECAO CONTRA PERFIS INDEVIDOS
    # =====================================================

    Write-Section "VALIDACAO DO CONTEXTO DE TESTES"

    $activeProfiles = @(
        $env:SPRING_PROFILES_ACTIVE -split '[,;\s]+' |
            Where-Object { $_ }
    )

    $forbiddenProfiles = @(
        "prod",
        "production",
        "prd",
        "staging",
        "homolog",
        "local-bootstrap"
    )

    foreach ($profile in $activeProfiles) {

        if ($profile -in $forbiddenProfiles) {

            throw "Perfil Spring inadequado para regressao: $profile"
        }
    }

    $externalOverrides = @(
        "SPRING_DATASOURCE_URL",
        "SPRING_DATASOURCE_USERNAME",
        "SPRING_DATASOURCE_PASSWORD",
        "SPRING_FLYWAY_URL",
        "SPRING_FLYWAY_USER",
        "SPRING_FLYWAY_PASSWORD",
        "SPRING_APPLICATION_JSON",
        "SPRING_CONFIG_LOCATION",
        "SPRING_CONFIG_ADDITIONAL_LOCATION"
    )

    foreach ($variable in $externalOverrides) {

        $value = [Environment]::GetEnvironmentVariable(
            $variable
        )

        if (-not [string]::IsNullOrWhiteSpace($value)) {

            throw "Remova a variavel $variable da sessao antes de testar."
        }
    }

    Write-Host "[OK] Validacoes basicas de ambiente aprovadas." `
        -ForegroundColor Green

    # =====================================================
    # 3. INVENTARIO DO PROJETO
    # =====================================================

    Write-Section "INVENTARIO DO PROJETO"

    $sourceFiles = @(
        Get-ChildItem `
            -Path "src\main\java" `
            -Filter "*.java" `
            -File `
            -Recurse
    )

    $testFiles = @(
        Get-ChildItem `
            -Path "src\test\java" `
            -Filter "*.java" `
            -File `
            -Recurse
    )

    $migrations = @(
        Get-ChildItem `
            -Path "src\main\resources\db\migration" `
            -Filter "*.sql" `
            -File `
            -Recurse
    )

    $inventory = [PSCustomObject]@{
        SourceJavaFiles = $sourceFiles.Count
        TestJavaFiles   = $testFiles.Count
        MigrationFiles  = $migrations.Count
    }

    $inventory | Format-List

    $inventory |
        ConvertTo-Json |
        Set-Content `
            -Path (Join-Path $reportDirectory "inventory.json") `
            -Encoding UTF8

    $migrations |
        Select-Object Name, Length |
        Export-Csv `
            -Path (Join-Path $reportDirectory "migrations.csv") `
            -NoTypeInformation `
            -Encoding UTF8

    # =====================================================
    # 4. EXECUCAO COMPLETA DO GRADLE
    # =====================================================

    Write-Section "EXECUTANDO REGRESSAO COMPLETA"

    $logFile = Join-Path `
        $reportDirectory `
        "gradle-execution.log"

    $gradleArguments = @(
        "clean",
        "build",
        "--no-build-cache",
        "--no-parallel",
        "--max-workers=1",
        "--console=plain",
        "--stacktrace"
    )

    Write-Host ""
    Write-Host "Comando:"
    Write-Host ".\gradlew.bat $($gradleArguments -join ' ')"
    Write-Host ""

    & $wrapper @gradleArguments 2>&1 |
        Tee-Object -FilePath $logFile |
        ForEach-Object {

            Write-Host $_
        }

    $gradleExitCode = $LASTEXITCODE

    # =====================================================
    # 5. LOCALIZACAO DOS RELATORIOS JUNIT
    # =====================================================

    Write-Section "CONSOLIDANDO RESULTADOS JUNIT"

    $testResultDirectory = Join-Path `
        $root `
        "build\test-results\test"

    if (-not (Test-Path $testResultDirectory)) {

        throw "Gradle nao gerou relatorios de testes. Consulte $logFile"
    }

    $xmlFiles = @(
        Get-ChildItem `
            -Path $testResultDirectory `
            -Filter "TEST-*.xml" `
            -File
    )

    if ($xmlFiles.Count -eq 0) {

        throw "Nenhum relatorio JUnit encontrado."
    }

    $xmlDestination = Join-Path `
        $reportDirectory `
        "junit-xml"

    New-Item `
        -ItemType Directory `
        -Path $xmlDestination `
        -Force |
        Out-Null

    foreach ($file in $xmlFiles) {

        Copy-Item `
            -LiteralPath $file.FullName `
            -Destination $xmlDestination
    }

    # =====================================================
    # 6. PROCESSAMENTO DAS SUITES
    # =====================================================

    $suiteResults = @()
    $testResults = @()

    foreach ($file in $xmlFiles) {

        [xml]$document = Get-Content `
            -LiteralPath $file.FullName `
            -Raw

        $suite = $document.testsuite

        $className = [string]$suite.name

        $module = Get-TestModule `
            -ClassName $className

        $total = [int]$suite.tests
        $failures = [int]$suite.failures
        $errors = [int]$suite.errors
        $skipped = [int]$suite.skipped

        $passed = $total - $failures - $errors - $skipped

        $seconds = [double]::Parse(
            [string]$suite.time,
            [System.Globalization.CultureInfo]::InvariantCulture
        )

        $successRate = if ($total -gt 0) {

            [math]::Round(
                ($passed / $total) * 100,
                2
            )

        } else {

            0
        }

        $suiteResults += [PSCustomObject]@{
            Module      = $module
            Suite       = $className
            Total       = $total
            Passed      = $passed
            Failures    = $failures
            Errors      = $errors
            Skipped     = $skipped
            Seconds     = [math]::Round($seconds, 3)
            SuccessRate = $successRate
        }

        foreach ($test in $suite.SelectNodes("testcase")) {

            $status = "PASSED"
            $message = ""
            $exceptionType = ""

            $failureNode = $test.SelectSingleNode("failure")
            $errorNode = $test.SelectSingleNode("error")
            $skippedNode = $test.SelectSingleNode("skipped")

            if ($null -ne $failureNode) {

                $status = "FAILED"
                $message = $failureNode.GetAttribute("message")
                $exceptionType = $failureNode.GetAttribute("type")

            } elseif ($null -ne $errorNode) {

                $status = "ERROR"
                $message = $errorNode.GetAttribute("message")
                $exceptionType = $errorNode.GetAttribute("type")

            } elseif ($null -ne $skippedNode) {

                $status = "SKIPPED"
                $message = $skippedNode.GetAttribute("message")
            }

            $testSeconds = [double]::Parse(
                $test.GetAttribute("time"),
                [System.Globalization.CultureInfo]::InvariantCulture
            )

            $testResults += [PSCustomObject]@{
                Module        = $module
                Class         = $test.GetAttribute("classname")
                Test          = $test.GetAttribute("name")
                Status        = $status
                Seconds       = [math]::Round($testSeconds, 3)
                ExceptionType = $exceptionType
                Message       = $message
            }
        }
    }

    # =====================================================
    # 7. CONSOLIDACAO POR MODULO
    # =====================================================

    Write-Section "RESULTADOS POR MODULO"

    $moduleResults = @(
        $suiteResults |
            Group-Object Module |
            ForEach-Object {

                $items = @($_.Group)

                $total = Get-Total $items "Total"
                $passed = Get-Total $items "Passed"
                $failures = Get-Total $items "Failures"
                $errors = Get-Total $items "Errors"
                $skipped = Get-Total $items "Skipped"

                $seconds = (
                    $items |
                        Measure-Object `
                            -Property Seconds `
                            -Sum
                ).Sum

                [PSCustomObject]@{
                    Module      = $_.Name
                    Suites      = $items.Count
                    Total       = $total
                    Passed      = $passed
                    Failures    = $failures
                    Errors      = $errors
                    Skipped     = $skipped
                    Seconds     = [math]::Round($seconds, 2)
                    SuccessRate = if ($total -gt 0) {

                        [math]::Round(
                            ($passed / $total) * 100,
                            2
                        )

                    } else {

                        0
                    }
                }
            } |
            Sort-Object Module
    )

    $moduleResults |
        Format-Table -AutoSize

    # =====================================================
    # 8. RESULTADO GERAL
    # =====================================================

    $totalTests = Get-Total $suiteResults "Total"
    $totalPassed = Get-Total $suiteResults "Passed"
    $totalFailures = Get-Total $suiteResults "Failures"
    $totalErrors = Get-Total $suiteResults "Errors"
    $totalSkipped = Get-Total $suiteResults "Skipped"

    $overallSuccessRate = if ($totalTests -gt 0) {

        [math]::Round(
            ($totalPassed / $totalTests) * 100,
            2
        )

    } else {

        0
    }

    $approved = (
        $gradleExitCode -eq 0 -and
        $totalTests -gt 0 -and
        $totalFailures -eq 0 -and
        $totalErrors -eq 0 -and
        ($AllowSkipped.IsPresent -or $totalSkipped -eq 0)
    )

    $stopwatch.Stop()

    $summary = [PSCustomObject]@{
        Project          = "SpaFlow API"
        ExecutionId      = "$timestamp-$runId"
        StartedAt        = $startedAt.ToString("o")
        FinishedAt       = (Get-Date).ToString("o")
        DurationSeconds  = [math]::Round(
            $stopwatch.Elapsed.TotalSeconds,
            2
        )
        Duration         = $stopwatch.Elapsed.ToString()
        Modules          = $moduleResults.Count
        Suites           = $suiteResults.Count
        Total            = $totalTests
        Passed           = $totalPassed
        Failures         = $totalFailures
        Errors           = $totalErrors
        Skipped          = $totalSkipped
        SuccessRate      = $overallSuccessRate
        GradleExitCode   = $gradleExitCode
        AllowSkipped     = $AllowSkipped.IsPresent
        Approved         = $approved
        SourceJavaFiles  = $sourceFiles.Count
        TestJavaFiles    = $testFiles.Count
        MigrationFiles   = $migrations.Count
        ReportDirectory  = $reportDirectory
    }

    Write-Section "RESULTADO GERAL DA REGRESSAO"

    $summary | Format-List

    # =====================================================
    # 9. EXPORTACAO DOS RELATORIOS
    # =====================================================

    Write-Section "EXPORTANDO RELATORIOS"

    $suiteResults |
        Sort-Object Module, Suite |
        Export-Csv `
            -Path (Join-Path $reportDirectory "suites.csv") `
            -NoTypeInformation `
            -Encoding UTF8

    $moduleResults |
        Export-Csv `
            -Path (Join-Path $reportDirectory "modules.csv") `
            -NoTypeInformation `
            -Encoding UTF8

    $testResults |
        Sort-Object Module, Class, Test |
        Export-Csv `
            -Path (Join-Path $reportDirectory "tests.csv") `
            -NoTypeInformation `
            -Encoding UTF8

    $summary |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -Path (Join-Path $reportDirectory "summary.json") `
            -Encoding UTF8

    $completeReport = [ordered]@{
        Summary = $summary
        Modules = @($moduleResults)
        Suites  = @($suiteResults)
        Tests   = @($testResults)
    }

    $completeReport |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -Path (Join-Path $reportDirectory "report.json") `
            -Encoding UTF8

    $problemTests = @(
        $testResults |
            Where-Object {
                $_.Status -ne "PASSED"
            }
    )

    if ($problemTests.Count -gt 0) {

        $problemTests |
            Export-Csv `
                -Path (Join-Path $reportDirectory "problems.csv") `
                -NoTypeInformation `
                -Encoding UTF8

        Write-Section "TESTES COM PROBLEMAS"

        $problemTests |
            Select-Object Module, Class, Test, Status, Message |
            Format-List
    }

    # =====================================================
    # 10. RELATORIO HTML DO GRADLE
    # =====================================================

    $htmlSource = Join-Path `
        $root `
        "build\reports\tests\test"

    $htmlDestination = Join-Path `
        $reportDirectory `
        "html"

    if (Test-Path $htmlSource) {

        Copy-Item `
            -LiteralPath $htmlSource `
            -Destination $htmlDestination `
            -Recurse `
            -Force
    }

    # =====================================================
    # 11. TESTES MAIS DEMORADOS
    # =====================================================

    Write-Section "TOP 15 SUITES MAIS DEMORADAS"

    $suiteResults |
        Sort-Object Seconds -Descending |
        Select-Object `
            -First 15 `
            -Property Module, Suite, Total, Seconds |
        Format-Table -AutoSize

    # =====================================================
    # 12. RESULTADO FINAL
    # =====================================================

    Write-Section "STATUS FINAL"

    Write-Host "Relatorios: $reportDirectory"

    if ($approved) {

        Write-Host ""
        Write-Host "[OK] REGRESSAO COMPLETA APROVADA." `
            -ForegroundColor Green

        Write-Host "$totalPassed de $totalTests testes aprovados." `
            -ForegroundColor Green

        $exitCode = 0

    } else {

        Write-Host ""
        Write-Host "[ERRO] REGRESSAO NAO APROVADA." `
            -ForegroundColor Red

        Write-Host "Falhas: $totalFailures"
        Write-Host "Erros: $totalErrors"
        Write-Host "Ignorados: $totalSkipped"
        Write-Host "Gradle exit code: $gradleExitCode"

        $exitCode = 1
    }

} catch {

    $stopwatch.Stop()

    Write-Host ""
    Write-Host "[ERRO] $($_.Exception.Message)" `
        -ForegroundColor Red

    $exitCode = 1

} finally {

    Pop-Location
}

exit $exitCode