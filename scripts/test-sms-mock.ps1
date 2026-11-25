$ErrorActionPreference = "Stop"

$baseUrl = "http://127.0.0.1:8091"

$headers = @{
    Authorization = "Bearer spaflow-local-token"
}

$cenarios = @(
    @{
        Nome = "Envio aceito"
        Telefone = "+5511999999999"
        Esperado = 202
    },
    @{
        Nome = "Provedor indisponivel"
        Telefone = "+15550100001"
        Esperado = 503
    },
    @{
        Nome = "Rate limit"
        Telefone = "+15550100002"
        Esperado = 429
    },
    @{
        Nome = "Destinatario invalido"
        Telefone = "+15550100003"
        Esperado = 400
    }
)

$resultados = foreach ($cenario in $cenarios) {

    $response = $null
    $statusCode = $null
    $erro = $null

    $body = @{
        to = $cenario.Telefone
        message = "SpaFlow OTP de teste: 123456"
    } | ConvertTo-Json -Compress

    try {

        $response = Invoke-WebRequest `
            -Uri "$baseUrl/v1/messages" `
            -Method Post `
            -Headers $headers `
            -ContentType "application/json" `
            -Body $body `
            -UseBasicParsing `
            -TimeoutSec 10 `
            -ErrorAction Stop

        $statusCode = [int]$response.StatusCode

    } catch {

        if ($null -ne $_.Exception.Response) {

            $statusCode = [int]$_.Exception.Response.StatusCode

        } else {

            $erro = $_.Exception.Message
        }
    }

    [PSCustomObject]@{
        Cenario = $cenario.Nome
        Esperado = $cenario.Esperado
        Recebido = $statusCode
        Aprovado = (
            $null -ne $statusCode -and
            $statusCode -eq $cenario.Esperado
        )
        Erro = $erro
    }
}

$resultados | Format-Table -AutoSize

$aprovados = @(
    $resultados | Where-Object { $_.Aprovado }
).Count

$total = @($resultados).Count

Write-Host ""
Write-Host "Total de cenarios: $total"
Write-Host "Aprovados: $aprovados"
Write-Host "Reprovados: $($total - $aprovados)"

if ($aprovados -ne $total) {

    Write-Host "VALIDACAO REPROVADA" -ForegroundColor Red

    exit 1
}

Write-Host "VALIDACAO APROVADA" -ForegroundColor Green

exit 0