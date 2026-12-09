& {
    $ErrorActionPreference = "Stop"

    # ========================================================
    # SPAFLOW - DASHBOARD OPERACIONAL
    # F5.2.C - VALIDACAO AUTOMATIZADA
    # Versao: 1.0.0
    # ========================================================

    $root = (Get-Location).Path

    $wrapper = Join-Path $root "gradlew.bat"

    if (-not (Test-Path -LiteralPath $wrapper -PathType Leaf)) {

        throw "Execute na raiz do backend SpaFlow."
    }

    $expected = [ordered]@{

        "DashboardPeriodTest" = 9

        "BookingStatusSummaryTest" = 8

        "OperationalDashboardApplicationServiceTest" = 8

        "DashboardGranularityTest" = 8

        "BookingTrendTest" = 8

        "BookingTrendApplicationServiceTest" = 10

        "TenantProvisioningIntegrationTest" = 10

        "OccupancyMetricsTest" = 11

        "OccupancyIntervalPolicyTest" = 14

        "OccupancyDashboardApplicationServiceTest" = 11
    }

    $expectedTotal = (
        $expected.Values |
            Measure-Object -Sum
    ).Sum

    $timestamp = Get-Date -Format "yyyyMMdd-HHmmss-fff"

    $reportDirectory = Join-Path `
        $root `
        "reports\dashboard-operational\$timestamp"

    New-Item `
        -ItemType Directory `
        -Path $reportDirectory `
        -Force |
        Out-Null

    $logFile = Join-Path `
        $reportDirectory `
        "gradle.log"

    $startedAt = Get-Date

    $startedAtUtc = $startedAt.ToUniversalTime()

    Write-Host ""
    Write-Host "SPAFLOW - F5.2.C" `
        -ForegroundColor Cyan

    Write-Host "Suites esperadas: $($expected.Count)"

    Write-Host "Testes esperados: $expectedTotal"

    Write-Host ""

    $gradleArguments = @(

        "compileJava",

        "compileTestJava",

        "test",

        "--tests",

        "com.spaflow.dashboard.*",

        "--tests",

        "*TenantProvisioningIntegrationTest",

        "--rerun-tasks",

        "--no-build-cache",

        "--no-parallel",

        "--max-workers=1",

        "--console=plain",

        "--stacktrace"
    )

    $previousErrorPreference =
        $ErrorActionPreference

    try {

        $ErrorActionPreference = "Continue"

        & $wrapper @gradleArguments 2>&1 |

            Tee-Object -FilePath $logFile

        $gradleExitCode = $LASTEXITCODE

    } finally {

        $ErrorActionPreference =
            $previousErrorPreference
    }

    $resultsDirectory = Join-Path `
        $root `
        "build\test-results\test"

    $xmlFiles = @()

    if (Test-Path -LiteralPath $resultsDirectory) {

        $xmlFiles = @(

            Get-ChildItem `
                -LiteralPath $resultsDirectory `
                -Filter "TEST-*.xml" `
                -File
        )
    }

    $results = @(

        foreach ($entry in $expected.GetEnumerator()) {

            $suiteName = $entry.Key

            $expectedTests = [int]$entry.Value

            $matches = @(

                $xmlFiles |

                    Where-Object {

                        $_.Name.EndsWith(

                            ".$suiteName.xml",

                            [StringComparison]::Ordinal
                        )
                    }
            )

            if ($matches.Count -ne 1) {

                [PSCustomObject]@{

                    Suite = $suiteName

                    Esperados = $expectedTests

                    Executados = 0

                    Aprovados = 0

                    Falhas = 0

                    Erros = 0

                    Ignorados = 0

                    Arquivos = $matches.Count

                    Atual = $false

                    Status = "INVALIDO"
                }

                continue
            }

            $file = $matches[0]

            $currentReport = (
                $file.LastWriteTimeUtc -ge $startedAtUtc
            )

            [xml]$document = Get-Content `
                -LiteralPath $file.FullName `
                -Raw `
                -Encoding UTF8

            $suite = $document.testsuite

            $tests = [int]$suite.tests

            $failures = [int]$suite.failures

            $errors = [int]$suite.errors

            $skipped = [int]$suite.skipped

            $passed = $tests `
                - $failures `
                - $errors `
                - $skipped

            $suiteApproved = (

                $currentReport -and

                $tests -eq $expectedTests -and

                $passed -eq $expectedTests -and

                $failures -eq 0 -and

                $errors -eq 0 -and

                $skipped -eq 0
            )

            [PSCustomObject]@{

                Suite = $suiteName

                Esperados = $expectedTests

                Executados = $tests

                Aprovados = $passed

                Falhas = $failures

                Erros = $errors

                Ignorados = $skipped

                Arquivos = $matches.Count

                Atual = $currentReport

                Status = if ($suiteApproved) {

                    "APROVADO"

                } else {

                    "REPROVADO"
                }
            }

            if (-not $suiteApproved) {

                foreach ($test in $suite.testcase) {

                    if ($null -ne $test.failure) {

                        Write-Host ""
                        Write-Host "FALHA: $($test.name)" `
                            -ForegroundColor Red

                        Write-Host $test.failure.message
                    }

                    if ($null -ne $test.error) {

                        Write-Host ""
                        Write-Host "ERRO: $($test.name)" `
                            -ForegroundColor Red

                        Write-Host $test.error.message
                    }
                }
            }

            if ($currentReport) {

                Copy-Item `
                    -LiteralPath $file.FullName `
                    -Destination $reportDirectory
            }
        }
    )

    $unexpectedFiles = @(

        $xmlFiles |

            Where-Object {

                $fileName = $_.Name

                $known = @(

                    $expected.Keys |

                        Where-Object {

                            $fileName.EndsWith(

                                ".$_.xml",

                                [StringComparison]::Ordinal
                            )
                        }
                )

                $known.Count -eq 0
            }
    )

    $invalidSuites = @(

        $results |

            Where-Object {

                $_.Status -ne "APROVADO"
            }
    )

    $executedSuites = @(

        $results |

            Where-Object {

                $_.Arquivos -eq 1 -and $_.Atual
            }
    )

    $currentResults = @(

        $results |

            Where-Object {

                $_.Atual
            }
    )

    $executedTotal = (

        $currentResults |

            Measure-Object Executados -Sum

    ).Sum

    $passedTotal = (

        $currentResults |

            Measure-Object Aprovados -Sum

    ).Sum

    $approved = (

        $gradleExitCode -eq 0 -and

        $invalidSuites.Count -eq 0 -and

        $unexpectedFiles.Count -eq 0 -and

        $executedSuites.Count -eq $expected.Count -and

        $executedTotal -eq $expectedTotal -and

        $passedTotal -eq $expectedTotal
    )

    $summary = [PSCustomObject]@{

        Fase = "F5.2.C"

        GradleExitCode = $gradleExitCode

        SuitesEsperadas = $expected.Count

        SuitesExecutadas = $executedSuites.Count

        TestesEsperados = $expectedTotal

        TestesExecutados = $executedTotal

        TestesAprovados = $passedTotal

        SuitesReprovadas = $invalidSuites.Count

        ArquivosInesperados = $unexpectedFiles.Count

        Inicio = $startedAt

        Termino = Get-Date

        Aprovado = $approved

        DiretorioRelatorio = $reportDirectory
    }

    $results |

        Export-Csv `
            -Path (Join-Path $reportDirectory "suites.csv") `
            -NoTypeInformation `
            -Encoding UTF8

    $summary |

        ConvertTo-Json -Depth 5 |

        Set-Content `
            -Path (Join-Path $reportDirectory "summary.json") `
            -Encoding UTF8

    Write-Host ""
    Write-Host "SPAFLOW - RESULTADO CONSOLIDADO" `
        -ForegroundColor Cyan

    $results |
        Format-Table -AutoSize

    $summary |
        Format-List

    if (-not $approved) {

        throw "F5.2.C - VALIDACAO REPROVADA."
    }

    Write-Host ""
    Write-Host `
        "[OK] F5.2.C - DASHBOARD OPERACIONAL APROVADO NOS TESTES SELECIONADOS." `
        -ForegroundColor Green
}