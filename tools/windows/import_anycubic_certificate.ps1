# Kobra X Remote - import the Anycubic Slicer Next client identity
# Windows PowerShell 5.1 compatible. PEM data is sent only to the authenticated
# Kobra X Slicer add-on over the private Tailscale network.
$ErrorActionPreference = "Stop"
$dll = "C:\Program Files\AnycubicSlicerNext\cloud_mqtt.dll"
if (-not (Test-Path -LiteralPath $dll -PathType Leaf)) { throw "DLL introuvable : $dll" }

$api = Read-Host "Adresse du slicer sur Tailscale (défaut : http://100.119.86.121:8098)"
if ([string]::IsNullOrWhiteSpace($api)) { $api = "http://100.119.86.121:8098" }
$api = $api.TrimEnd("/")
$secureToken = Read-Host "Jeton API du module Kobra X Slicer" -AsSecureString
$ptr = [IntPtr]::Zero
$token = $null
try {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureToken)
    $token = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    Write-Host "Lecture locale de cloud_mqtt.dll..."
    $bytes = [System.IO.File]::ReadAllBytes($dll)
    $content = [System.Text.Encoding]::GetEncoding(28591).GetString($bytes)

    $certMatches = [regex]::Matches($content, '(?s)-----BEGIN CERTIFICATE-----\s*[A-Za-z0-9+/=\r\n]+?\s*-----END CERTIFICATE-----')
    $keyMatches = [regex]::Matches($content, '(?s)-----BEGIN (?:RSA |EC )?PRIVATE KEY-----\s*[A-Za-z0-9+/=\r\n]+?\s*-----END (?:RSA |EC )?PRIVATE KEY-----')
    if ($certMatches.Count -lt 1 -or $certMatches.Count -gt 8 -or $keyMatches.Count -lt 1 -or $keyMatches.Count -gt 4) {
        throw "Nombre de blocs PEM inattendu. Certificats=$($certMatches.Count), cles=$($keyMatches.Count). Aucun fichier n'a ete transmis."
    }

    $certificates = @()
    foreach ($match in $certMatches) {
        $pem = $match.Value.Trim() + [char]10
        $certificates += [Convert]::ToBase64String([System.Text.Encoding]::ASCII.GetBytes($pem))
    }
    $keys = @()
    foreach ($match in $keyMatches) {
        $pem = $match.Value.Trim() + [char]10
        $keys += [Convert]::ToBase64String([System.Text.Encoding]::ASCII.GetBytes($pem))
    }

    $payload = @{ certificates = $certificates; keys = $keys } | ConvertTo-Json -Depth 4 -Compress
    Write-Host "Envoi authentifie des blocs PEM au Raspberry Pi..."
    $headers = @{ Authorization = "Bearer $token" }
    $params = @{
        Uri = "$api/api/printer/certificate"
        Method = "Post"
        Headers = $headers
        ContentType = "application/json"
        Body = $payload
        TimeoutSec = 30
    }
    $result = Invoke-RestMethod @params
    if ($result.ok -ne $true) { throw "Le serveur n'a pas confirme l'installation." }
    Write-Host "SUCCES : certificat AnycubicSlicer reconnu et paire de cle verifiee sur le Raspberry Pi."
    Write-Host "Aucune commande n'a ete envoyee a l'imprimante."
}
finally {
    if ($ptr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
    $token = $null
    $secureToken = $null
    $content = $null
    $bytes = $null
    $payload = $null
    $certificates = $null
    $keys = $null
    $headers = $null
    $params = $null
}
