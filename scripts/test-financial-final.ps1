# ============================================================
# SPAFLOW - REGRESSAO FINANCEIRA FINAL
# Versao: 2.0
# Compatibilidade: Windows PowerShell 5.1 / PowerShell 7
# ============================================================

$ErrorActionPreference = "Stop"

Set-StrictMode -Version Latest

# ============================================================
# CONFIGURACOES
# ============================================================

$root = [System.IO.Path]::GetFullPath(
    (Join-Path $PSScriptRoot "..")
)

$gradle = Join-Path $root "gradlew.bat"

$resultsDirectory = Join-Path `
    $root `
    "build\test-results\test"

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss-fff"

$reportDirectory = Join-Path `
    $root `
    "reports\financial-final\$timestamp"

$utf8WithoutBom = New-Object `
    System.Text.UTF8Encoding($false)

$invariantCulture = `
    [System.Globalization.CultureInfo]::InvariantCulture

$expected = [ordered]@{

    "FinancialRequestFingerprintTest" = 6

    "FinancialExpenseRequestFingerprintTest" = 12

    "FinancialExpenseOperationValidatorTest" = 18

    "FinancialAccumulatedTotalsTest" = 12

    "FinancialDomainTest" = 32

    "ExpenseBalanceCalculatorTest" = 18

    "FinancialExpenseDomainTest" = 24

    "FinancialAdvancedConcurrencyIntegrationTest" = 4

    "FinancialConcurrencyIntegrationTest" = 5

    "FinancialHttpIntegrationTest" = 30

    "FinancialPersistenceIntegrationTest" = 5

    "FinancialUseCasesIntegrationTest" = 20

    "FinancialExpensePersistenceIntegrationTest" = 15

    "FinancialExpenseUseCasesIntegrationTest" = 38

    "FinancialExpenseConcurrencyIntegrationTest" = 6

    "FinancialExpenseHttpIntegrationTest" = 41

    "CashFlowMovementTest" = 8

    "CashFlowSummaryTest" = 8

    "FinancialExpenseQueryIntegrationTest" = 20

    "CashFlowIntegrationTest" = 16

    "FinancialSecurityIntegrationTest" = 12
}

$expectedSecurityTests = 17

$expectedSecuritySuites = 2

$expectedFinancialTests = [int](
    $expected.Values |
        Measure-Object -Sum
).Sum

$expectedTotalTests = (
    $expectedFinancialTests +
    $expectedSecurityTests
)

$expectedTotalSuites = (
    $expected.Count +
    $expectedSecuritySuites
)

# ============================================================
# FUNCOES AUXILIARES
# ============================================================

function Write-Section {

    param(
        [Parameter(Mandatory = $true)]
        [string]$Title
    )

    Write-Host ""

    Write-Host `
        "==========================================" `
        -ForegroundColor Cyan

    Write-Host $Title `
        -ForegroundColor Cyan

    Write-Host `
        "==========================================" `
        -ForegroundColor Cyan
}

function Save-Json {

    param(
        [Parameter(Mandatory = $true)]
        [object]$Value,

        [Parameter(Mandatory = $true)]
        [string]$Path
    )

    $json = $Value |
        ConvertTo-Json -Depth 10

    [System.IO.File]::WriteAllText(
        $Path,
        $json,
        $utf8WithoutBom
    )
}

function Invoke-NativeProcess {

    param(
        [Parameter(Mandatory = $true)]
        [string]$FilePath,

        [Parameter(Mandatory = $true)]
        [AllowEmptyString()]
        [string]$Arguments,

        [Parameter(Mandatory = $true)]
        [string]$WorkingDirectory
    )

    $startInfo = New-Object `
        System.Diagnostics.ProcessStartInfo

    $startInfo.FileName = $FilePath

    $startInfo.Arguments = $Arguments

    $startInfo.WorkingDirectory = $WorkingDirectory

    $startInfo.UseShellExecute = $false

    $startInfo.RedirectStandardOutput = $true

    $startInfo.RedirectStandardError = $true

    $startInfo.CreateNoWindow = $true

    $process = New-Object `
        System.Diagnostics.Process

    $process.StartInfo = $startInfo

    $stopwatch = `
        [System.Diagnostics.Stopwatch]::StartNew()

    try {

        if (-not $process.Start()) {

            throw "Nao foi possivel iniciar: $FilePath"
        }

        # Leitura simultanea dos dois fluxos.
        # Evita deadlock por preenchimento dos buffers.

        $stdoutTask = `
            $process.StandardOutput.ReadToEndAsync()

        $stderrTask = `
            $process.StandardError.ReadToEndAsync()

        $process.WaitForExit()

        $stdout = $stdoutTask.GetAwaiter().GetResult()

        $stderr = $stderrTask.GetAwaiter().GetResult()

        $exitCode = $process.ExitCode

        $stopwatch.Stop()

        return [PSCustomObject]@{

            ExitCode = $exitCode

            StandardOutput = $stdout

            StandardError = $stderr

            DurationSeconds = [Math]::Round(
                $stopwatch.Elapsed.TotalSeconds,
                2
            )
        }

    } finally {

        $process.Dispose()
    }
}

function Invoke-Gradle {

    param(
        [Parameter(Mandatory = $true)]
        [string]$Arguments,

        [Parameter(Mandatory = $true)]
        [string]$LogPath
    )

    $commandProcessor = $env:ComSpec

    if (
        [string]::IsNullOrWhiteSpace(
            $commandProcessor
        )
    ) {

        throw "ComSpec nao encontrado."
    }

    if (
        -not (
            Test-Path -LiteralPath $commandProcessor
        )
    ) {

        throw "cmd.exe nao encontrado."
    }

    # Executa o Gradle Wrapper por meio do cmd.exe.
    # As aspas preservam caminhos que possuem espacos.

    $commandArguments = (
        '/d /s /c ""{0}" {1}"' -f `
            $gradle, `
            $Arguments
    )

    Write-Host ""

    Write-Host `
        "Executando: gradlew.bat $Arguments" `
        -ForegroundColor DarkCyan

    $result = Invoke-NativeProcess `
        -FilePath $commandProcessor `
        -Arguments $commandArguments `
        -WorkingDirectory $root

    $logContent = @(

        "COMMAND: gradlew.bat $Arguments"

        "EXIT CODE: $($result.ExitCode)"

        "DURATION: $($result.DurationSeconds) seconds"

        ""

        "================ STDOUT ================"

        $result.StandardOutput

        ""

        "================ STDERR ================"

        $result.StandardError

    ) -join [Environment]::NewLine

    [System.IO.File]::WriteAllText(
        $LogPath,
        $logContent,
        $utf8WithoutBom
    )

    if (
        -not [string]::IsNullOrWhiteSpace(
            $result.StandardOutput
        )
    ) {

        Write-Host `
            $result.StandardOutput.TrimEnd()
    }

    if (
        -not [string]::IsNullOrWhiteSpace(
            $result.StandardError
        )
    ) {

        Write-Host `
            $result.StandardError.TrimEnd() `
            -ForegroundColor Yellow
    }

    Write-Host ""

    Write-Host "Exit code: $($result.ExitCode)"

    Write-Host `
        "Duracao: $($result.DurationSeconds) segundos"

    Write-Host "Log: $LogPath"

    return $result
}

function Get-IntegerSum {

    param(
        [AllowEmptyCollection()]
        [object[]]$Items,

        [Parameter(Mandatory = $true)]
        [string]$Property
    )

    if ($Items.Count -eq 0) {

        return 0
    }

    return [int](
        $Items |
            Measure-Object `
                -Property $Property `
                -Sum
    ).Sum
}

function Assert-SafeEnvironment {

    Write-Section "VALIDACAO DO AMBIENTE"

    if (
        -not (
            Test-Path -LiteralPath $gradle
        )
    ) {

        throw "Gradle Wrapper nao encontrado: $gradle"
    }

    # Impede a execucao com perfis inadequados.

    $profiles = [Environment]::GetEnvironmentVariable(
        "SPRING_PROFILES_ACTIVE"
    )

    if (
        -not [string]::IsNullOrWhiteSpace(
            $profiles
        )
    ) {

        $activeProfiles = @(
            $profiles -split '[,;\s]+' |
                Where-Object {
                    -not [string]::IsNullOrWhiteSpace($_)
                }
        )

        foreach ($profile in $activeProfiles) {

            if (
                $profile -match `
                    '^(prod|production|local-bootstrap)$'
            ) {

                throw "Perfil nao autorizado: $profile"
            }
        }
    }

    # Evita sobrescrita acidental das configuracoes
    # de banco de dados dos testes.

    $blockedVariables = @(

        "SPRING_DATASOURCE_URL"

        "SPRING_DATASOURCE_USERNAME"

        "SPRING_DATASOURCE_PASSWORD"

        "SPRING_FLYWAY_URL"

        "SPRING_FLYWAY_USER"

        "SPRING_FLYWAY_PASSWORD"

        "SPRING_APPLICATION_JSON"
    )

    foreach ($variable in $blockedVariables) {

        $value = `
            [Environment]::GetEnvironmentVariable(
                $variable
            )

        if (
            -not [string]::IsNullOrWhiteSpace(
                $value
            )
        ) {

            throw (
                "Variavel externa nao permitida: " +
                $variable
            )
        }
    }

    Write-Host `
        "[OK] Configuracoes externas verificadas." `
        -ForegroundColor Green

    # Verificacao do Java.

    $javaCommand = Get-Command `
        java.exe `
        -ErrorAction Stop

    $javaPath = $javaCommand.Source

    if (
        -not [string]::IsNullOrWhiteSpace(
            $env:JAVA_HOME
        )
    ) {

        $javaPath = Join-Path `
            $env:JAVA_HOME `
            "bin\java.exe"

        if (
            -not (
                Test-Path -LiteralPath $javaPath
            )
        ) {

            throw "JAVA_HOME invalido."
        }
    }

    $javaResult = Invoke-NativeProcess `
        -FilePath $javaPath `
        -Arguments "-version" `
        -WorkingDirectory $root

    $javaVersion = (
        $javaResult.StandardOutput +
        "`n" +
        $javaResult.StandardError
    )

    if ($javaResult.ExitCode -ne 0) {

        throw "Falha ao consultar a versao do Java."
    }

    if (
        $javaVersion -notmatch `
            '(?m)(?:openjdk|java) version "21(?:[.\-+]|")'
    ) {

        throw "Java 21 obrigatorio. Detectado: $javaVersion"
    }

    Write-Host $javaVersion.Trim()

    Write-Host `
        "[OK] Java 21 validado." `
        -ForegroundColor Green

    # Verificacao do Docker.

    $dockerCommand = Get-Command `
        docker.exe `
        -ErrorAction Stop

    $dockerResult = Invoke-NativeProcess `
        -FilePath $dockerCommand.Source `
        -Arguments "info --format {{.ServerVersion}}" `
        -WorkingDirectory $root

    if ($dockerResult.ExitCode -ne 0) {

        throw (
            "Docker indisponivel. " +
            $dockerResult.StandardError
        )
    }

    Write-Host (
        "Docker Server: " +
        $dockerResult.StandardOutput.Trim()
    )

    Write-Host `
        "[OK] Docker disponivel." `
        -ForegroundColor Green
}

# ============================================================
# PREPARACAO DOS RELATORIOS
# ============================================================

New-Item `
    -ItemType Directory `
    -Path $reportDirectory `
    -Force | Out-Null

$compileLog = Join-Path `
    $reportDirectory `
    "compile.log"

$testLog = Join-Path `
    $reportDirectory `
    "test.log"

$summaryPath = Join-Path `
    $reportDirectory `
    "summary.json"

$suitesPath = Join-Path `
    $reportDirectory `
    "suites.csv"

$errorPath = Join-Path `
    $reportDirectory `
    "execution-error.txt"

$xmlDirectory = Join-Path `
    $reportDirectory `
    "xml"

$startedAt = Get-Date

$testStartedAt = $null

$compileExitCode = -1

$testExitCode = -1

$approved = $false

$summarySaved = $false

$allSuites = @()

Push-Location $root

try {

    Write-Section "SPAFLOW - REGRESSAO FINANCEIRA FINAL V2"

    Write-Host "PowerShell: $($PSVersionTable.PSVersion)"

    Write-Host "Raiz: $root"

    Write-Host "Relatorios: $reportDirectory"

    Write-Host "Suites esperadas: $expectedTotalSuites"

    Write-Host "Testes esperados: $expectedTotalTests"

    Assert-SafeEnvironment

    # ========================================================
    # ETAPA 1 - COMPILACAO
    # ========================================================

    Write-Section "ETAPA 1 - COMPILACAO"

    $compileResult = Invoke-Gradle `
        -Arguments (
            "compileJava compileTestJava " +
            "--console=plain --stacktrace"
        ) `
        -LogPath $compileLog

    $compileExitCode = $compileResult.ExitCode

    if ($compileExitCode -ne 0) {

        throw (
            "Falha na compilacao. Exit code: " +
            $compileExitCode
        )
    }

    # ========================================================
    # ETAPA 2 - REGRESSAO
    # ========================================================

    Write-Section "ETAPA 2 - REGRESSAO FINANCEIRA E RBAC"

    # Remove exclusivamente os resultados XML anteriores.

    if (
        Test-Path -LiteralPath $resultsDirectory
    ) {

        Get-ChildItem `
            -LiteralPath $resultsDirectory `
            -File `
            -Filter "TEST-*.xml" |
            Remove-Item -Force
    }

    $testStartedAt = Get-Date

    # O --rerun esta associado especificamente
    # a tarefa test, evitando reaproveitamento
    # de resultados de testes anteriores.

    $testArguments = (

        'test --rerun ' +

        '--tests "com.spaflow.financial.*" ' +

        '--tests "*Permission*Test" ' +

        '--tests "*Provisioning*Test" ' +

        '--no-build-cache ' +

        '--no-parallel ' +

        '--max-workers=1 ' +

        '--console=plain ' +

        '--stacktrace'
    )

    $testResult = Invoke-Gradle `
        -Arguments $testArguments `
        -LogPath $testLog

    $testExitCode = $testResult.ExitCode

    # Mesmo se os testes falharem, continua para
    # coletar os relatorios XML disponiveis.

    # ========================================================
    # ETAPA 3 - INVENTARIO
    # ========================================================

    Write-Section "ETAPA 3 - INVENTARIO DOS RESULTADOS"

    if (
        -not (
            Test-Path -LiteralPath $resultsDirectory
        )
    ) {

        throw "Diretorio de resultados nao encontrado."
    }

    $files = @(

        Get-ChildItem `
            -LiteralPath $resultsDirectory `
            -File `
            -Filter "TEST-*.xml"
    )

    if ($files.Count -eq 0) {

        throw "Nenhum resultado XML encontrado."
    }

    # Preserva os XMLs antes de iniciar a validacao.

    New-Item `
        -ItemType Directory `
        -Path $xmlDirectory `
        -Force | Out-Null

    foreach ($file in $files) {

        Copy-Item `
            -LiteralPath $file.FullName `
            -Destination $xmlDirectory `
            -Force
    }

    $allSuites = @(

        foreach ($file in $files) {

            [xml]$document = Get-Content `
                -LiteralPath $file.FullName `
                -Raw `
                -Encoding UTF8

            $suite = $document.SelectSingleNode(
                "/testsuite"
            )

            if ($null -eq $suite) {

                throw "XML invalido: $($file.Name)"
            }

            $fullName = $suite.GetAttribute("name")

            if (
                [string]::IsNullOrWhiteSpace(
                    $fullName
                )
            ) {

                throw "Suite sem nome: $($file.Name)"
            }

            $shortName = (
                $fullName -split '\.'
            )[-1]

            $requiredAttributes = @(

                "tests"

                "failures"

                "errors"

                "skipped"

                "time"
            )

            foreach ($attribute in $requiredAttributes) {

                if (
                    -not $suite.HasAttribute(
                        $attribute
                    )
                ) {

                    throw (
                        "Atributo ausente: " +
                        "$attribute em $fullName"
                    )
                }
            }

            $tests = [int]$suite.GetAttribute(
                "tests"
            )

            $failures = [int]$suite.GetAttribute(
                "failures"
            )

            $errors = [int]$suite.GetAttribute(
                "errors"
            )

            $skipped = [int]$suite.GetAttribute(
                "skipped"
            )

            $passed = (
                $tests -
                $failures -
                $errors -
                $skipped
            )

            if (
                $tests -lt 0 -or
                $failures -lt 0 -or
                $errors -lt 0 -or
                $skipped -lt 0 -or
                $passed -lt 0
            ) {

                throw "Contagem XML invalida: $fullName"
            }

            $testCases = $suite.SelectNodes(
                "testcase"
            )

            if ($testCases.Count -ne $tests) {

                throw (
                    "Quantidade de testcases divergente: " +
                    $fullName
                )
            }

            $durationSeconds = [double]::Parse(
                $suite.GetAttribute("time"),
                $invariantCulture
            )

            [PSCustomObject]@{

                Suite = $shortName

                FullName = $fullName

                Tests = $tests

                Passed = $passed

                Failures = $failures

                Errors = $errors

                Skipped = $skipped

                Financial = (
                    $fullName -like `
                        "com.spaflow.financial.*"
                )

                DurationSeconds = $durationSeconds
            }
        }
    )

    $financialSuites = @(

        $allSuites |
            Where-Object {
                $_.Financial
            }
    )

    $securitySuites = @(

        $allSuites |
            Where-Object {
                -not $_.Financial
            }
    )

    $financialNames = @(

        $financialSuites |
            ForEach-Object {
                $_.Suite
            }
    )

    $missing = @(

        foreach ($name in $expected.Keys) {

            if ($name -notin $financialNames) {

                $name
            }
        }
    )

    $unexpected = @(

        $financialSuites |
            Where-Object {

                $_.Suite -notin $expected.Keys
            }
    )

    $invalidCounts = @(

        foreach ($suite in $financialSuites) {

            if ($expected.Contains($suite.Suite)) {

                $expectedCount = [int](
                    $expected[$suite.Suite]
                )

                if ($suite.Tests -ne $expectedCount) {

                    [PSCustomObject]@{

                        Suite = $suite.Suite

                        Expected = $expectedCount

                        Actual = $suite.Tests
                    }
                }
            }
        }
    )

    $duplicateSuites = @(

        $allSuites |
            Group-Object FullName |
            Where-Object {
                $_.Count -gt 1
            }
    )

    $duplicateFinancialNames = @(

        $financialSuites |
            Group-Object Suite |
            Where-Object {
                $_.Count -gt 1
            }
    )

    # ========================================================
    # TOTALIZADORES
    # ========================================================

    $financialTests = Get-IntegerSum `
        -Items $financialSuites `
        -Property "Tests"

    $financialPassed = Get-IntegerSum `
        -Items $financialSuites `
        -Property "Passed"

    $securityTests = Get-IntegerSum `
        -Items $securitySuites `
        -Property "Tests"

    $securityPassed = Get-IntegerSum `
        -Items $securitySuites `
        -Property "Passed"

    $totalTests = Get-IntegerSum `
        -Items $allSuites `
        -Property "Tests"

    $totalPassed = Get-IntegerSum `
        -Items $allSuites `
        -Property "Passed"

    $totalFailures = Get-IntegerSum `
        -Items $allSuites `
        -Property "Failures"

    $totalErrors = Get-IntegerSum `
        -Items $allSuites `
        -Property "Errors"

    $totalSkipped = Get-IntegerSum `
        -Items $allSuites `
        -Property "Skipped"

    # ========================================================
    # CRITERIOS DE APROVACAO
    # ========================================================

    $approved = (

        $compileExitCode -eq 0 -and

        $testExitCode -eq 0 -and

        $missing.Count -eq 0 -and

        $unexpected.Count -eq 0 -and

        $invalidCounts.Count -eq 0 -and

        $duplicateSuites.Count -eq 0 -and

        $duplicateFinancialNames.Count -eq 0 -and

        $financialSuites.Count -eq $expected.Count -and

        $financialTests -eq $expectedFinancialTests -and

        $financialPassed -eq $expectedFinancialTests -and

        $securitySuites.Count -eq $expectedSecuritySuites -and

        $securityTests -eq $expectedSecurityTests -and

        $securityPassed -eq $expectedSecurityTests -and

        $allSuites.Count -eq $expectedTotalSuites -and

        $totalTests -eq $expectedTotalTests -and

        $totalPassed -eq $expectedTotalTests -and

        $totalFailures -eq 0 -and

        $totalErrors -eq 0 -and

        $totalSkipped -eq 0
    )

    # ========================================================
    # EXIBICAO DOS RESULTADOS
    # ========================================================

    Write-Section "SUITES FINANCEIRAS"

    $financialSuites |
        Sort-Object Suite |
        Format-Table `
            Suite, `
            Tests, `
            Passed, `
            Failures, `
            Errors, `
            Skipped `
            -AutoSize

    Write-Section "SUITES DE SEGURANCA E RBAC"

    $securitySuites |
        Sort-Object Suite |
        Format-Table `
            Suite, `
            Tests, `
            Passed, `
            Failures, `
            Errors, `
            Skipped `
            -AutoSize

    if ($missing.Count -gt 0) {

        Write-Host `
            "SUITES AUSENTES" `
            -ForegroundColor Red

        $missing |
            ForEach-Object {
                Write-Host $_
            }
    }

    if ($unexpected.Count -gt 0) {

        Write-Host `
            "SUITES INESPERADAS" `
            -ForegroundColor Yellow

        $unexpected |
            Format-Table -AutoSize
    }

    if ($invalidCounts.Count -gt 0) {

        Write-Host `
            "CONTAGENS INVALIDAS" `
            -ForegroundColor Red

        $invalidCounts |
            Format-Table -AutoSize
    }

    if ($duplicateSuites.Count -gt 0) {

        Write-Host `
            "SUITES DUPLICADAS" `
            -ForegroundColor Red

        $duplicateSuites |
            Format-Table Name, Count -AutoSize
    }

    if ($duplicateFinancialNames.Count -gt 0) {

        Write-Host `
            "NOMES FINANCEIROS DUPLICADOS" `
            -ForegroundColor Red

        $duplicateFinancialNames |
            Format-Table Name, Count -AutoSize
    }

    # ========================================================
    # DETALHAMENTO DE TESTES COM FALHA
    # ========================================================

    $failedTests = @(

        foreach ($file in $files) {

            [xml]$document = Get-Content `
                -LiteralPath $file.FullName `
                -Raw `
                -Encoding UTF8

            $nodes = $document.SelectNodes(
                "/testsuite/testcase[failure or error]"
            )

            foreach ($node in $nodes) {

                $problem = $node.SelectSingleNode(
                    "failure | error"
                )

                [PSCustomObject]@{

                    ClassName = $node.GetAttribute(
                        "classname"
                    )

                    TestName = $node.GetAttribute(
                        "name"
                    )

                    Type = $problem.GetAttribute(
                        "type"
                    )

                    Message = $problem.GetAttribute(
                        "message"
                    )
                }
            }
        }
    )

    if ($failedTests.Count -gt 0) {

        Write-Section "TESTES COM FALHA"

        $failedTests |
            Format-List

        $failedTestsPath = Join-Path `
            $reportDirectory `
            "failed-tests.csv"

        $failedTests |
            Export-Csv `
                -LiteralPath $failedTestsPath `
                -NoTypeInformation `
                -Encoding UTF8
    }

    # ========================================================
    # RELATORIO CONSOLIDADO
    # ========================================================

    $finishedAt = Get-Date

    $duration = $finishedAt - $startedAt

    $summary = [PSCustomObject]@{

        ScriptVersion = "2.0"

        PowerShellVersion = (
            $PSVersionTable.PSVersion.ToString()
        )

        StartedAt = $startedAt.ToString("o")

        TestStartedAt = $testStartedAt.ToString("o")

        FinishedAt = $finishedAt.ToString("o")

        DurationSeconds = [Math]::Round(
            $duration.TotalSeconds,
            2
        )

        CompileDurationSeconds = (
            $compileResult.DurationSeconds
        )

        TestDurationSeconds = (
            $testResult.DurationSeconds
        )

        CompileExitCode = $compileExitCode

        TestExitCode = $testExitCode

        ExpectedFinancialSuites = $expected.Count

        ExecutedFinancialSuites = $financialSuites.Count

        ExpectedFinancialTests = $expectedFinancialTests

        ExecutedFinancialTests = $financialTests

        PassedFinancialTests = $financialPassed

        ExpectedSecuritySuites = $expectedSecuritySuites

        ExecutedSecuritySuites = $securitySuites.Count

        ExpectedSecurityTests = $expectedSecurityTests

        ExecutedSecurityTests = $securityTests

        PassedSecurityTests = $securityPassed

        ExpectedTotalSuites = $expectedTotalSuites

        ExecutedTotalSuites = $allSuites.Count

        ExpectedTotalTests = $expectedTotalTests

        TotalTests = $totalTests

        TotalPassed = $totalPassed

        TotalFailures = $totalFailures

        TotalErrors = $totalErrors

        TotalSkipped = $totalSkipped

        MissingSuites = $missing.Count

        UnexpectedSuites = $unexpected.Count

        InvalidCounts = $invalidCounts.Count

        DuplicateSuites = $duplicateSuites.Count

        DuplicateFinancialNames = (
            $duplicateFinancialNames.Count
        )

        ExecutionComplete = $true

        Approved = $approved

        ReportDirectory = $reportDirectory
    }

    $allSuites |
        Sort-Object FullName |
        Export-Csv `
            -LiteralPath $suitesPath `
            -NoTypeInformation `
            -Encoding UTF8

    Save-Json `
        -Value $summary `
        -Path $summaryPath

    $summarySaved = $true

    Write-Section "RESULTADO CONSOLIDADO"

    $summary | Format-List

    if (-not $approved) {

        throw "Regressao financeira final nao aprovada."
    }

    Write-Host ""

    Write-Host `
        "==========================================" `
        -ForegroundColor Green

    Write-Host `
        "REGRESSAO FINANCEIRA FINAL APROVADA" `
        -ForegroundColor Green

    Write-Host `
        "==========================================" `
        -ForegroundColor Green

} catch {

    $errorMessage = $_ | Out-String

    [System.IO.File]::WriteAllText(
        $errorPath,
        $errorMessage,
        $utf8WithoutBom
    )

    if (-not $summarySaved) {

        $finishedAt = Get-Date

        $failureSummary = [PSCustomObject]@{

            ScriptVersion = "2.0"

            StartedAt = $startedAt.ToString("o")

            FinishedAt = $finishedAt.ToString("o")

            DurationSeconds = [Math]::Round(
                ($finishedAt - $startedAt).TotalSeconds,
                2
            )

            CompileExitCode = $compileExitCode

            TestExitCode = $testExitCode

            ExpectedTotalTests = $expectedTotalTests

            ExpectedTotalSuites = $expectedTotalSuites

            ExecutionComplete = $false

            Approved = $false

            Error = $_.Exception.Message

            ReportDirectory = $reportDirectory
        }

        Save-Json `
            -Value $failureSummary `
            -Path $summaryPath
    }

    Write-Host ""

    Write-Host `
        "REGRESSAO FINANCEIRA NAO APROVADA" `
        -ForegroundColor Red

    Write-Host `
        $_.Exception.Message `
        -ForegroundColor Red

    Write-Host "Relatorios: $reportDirectory"

    throw

} finally {

    Pop-Location
}
