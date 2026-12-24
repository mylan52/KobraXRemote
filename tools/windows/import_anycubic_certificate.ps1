# Kobra X Remote - import the Anycubic Slicer Next client identity
# Windows PowerShell 5.1 compatible. PEM data is sent only to the authenticated
# Kobra X Slicer add-on over the private Tailscale network.
$ErrorActionPreference = "Stop"
$dll = "C:\Program Files\AnycubicSlicerNext\cloud_mqtt.dll"
if (-not (Test-Path -LiteralPath $dll -PathType Leaf)) { throw "DLL introuvable : $dll" }

$api = Read-Host "Adresse Tailscale du slicer (défaut : http://100.119.86.121:8098)"
if ([string]::IsNullOrWhiteSpace($api)) { $api = "http://100.119.86.121:8098" }
$api = $api.TrimEnd("/")
$uri = $null
if (-not [System.Uri]::TryCreate($api, [System.UriKind]::Absolute, [ref]$uri)) {
    throw "URL invalide."
}
if (($uri.Scheme -ne "http" -and $uri.Scheme -ne "https") -or
    $uri.Port -ne 8098 -or $uri.UserInfo -or $uri.Query -or $uri.Fragment -or
    ($uri.AbsolutePath -ne "/") -or
    $uri.HostNameType -ne [System.UriHostNameType]::IPv4) {
    throw "URL refusée : une IPv4 Tailscale sur le port 8098, sans identifiants ni chemin, est obligatoire."
}
$ip = $null
if (-not [System.Net.IPAddress]::TryParse($uri.Host, [ref]$ip) -or
    $ip.AddressFamily -ne [System.Net.Sockets.AddressFamily]::InterNetwork) {
    throw "Adresse IPv4 invalide."
}
$octets = $ip.GetAddressBytes()
if ($octets[0] -ne 100 -or $octets[1] -lt 64 -or $octets[1] -gt 127) {
    throw "Adresse refusée : le transfert de clé privée est autorisé uniquement vers une adresse Tailscale (100.64.0.0/10)."
}
$api = $uri.GetLeftPart([System.UriPartial]::Authority)
$secureToken = Read-Host "Jeton longue durée Home Assistant (le même que dans Any Remote)" -AsSecureString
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
