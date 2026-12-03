using namespace System.Security.Cryptography
using namespace System.Security.Cryptography.X509Certificates

param([Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'

# These keys are disposable fixtures for the debug build's isolated TLS trust store.
$issuerKey = [RSA]::Create(2048)
$serverKey = [RSA]::Create(2048)
try {
    $hash = [HashAlgorithmName]::SHA256
    $padding = [RSASignaturePadding]::Pkcs1
    $issuer = [CertificateRequest]::new('CN=Downwind Debug TLS Fixture CA', $issuerKey, $hash, $padding)
    $issuer.CertificateExtensions.Add([X509BasicConstraintsExtension]::new($true, $true, 0, $true))
    $issuer.CertificateExtensions.Add([X509KeyUsageExtension]::new([X509KeyUsageFlags]::KeyCertSign, $true))
    $issuerId = [X509SubjectKeyIdentifierExtension]::new($issuer.PublicKey, $false)
    $issuer.CertificateExtensions.Add($issuerId)

    $leaf = [CertificateRequest]::new('CN=downwind.test', $serverKey, $hash, $padding)
    $leaf.CertificateExtensions.Add([X509BasicConstraintsExtension]::new($false, $false, 0, $true))
    $leaf.CertificateExtensions.Add([X509KeyUsageExtension]::new([X509KeyUsageFlags]::DigitalSignature, $true))
    $leaf.CertificateExtensions.Add([X509SubjectKeyIdentifierExtension]::new($leaf.PublicKey, $false))
    $leaf.CertificateExtensions.Add([X509AuthorityKeyIdentifierExtension]::CreateFromSubjectKeyIdentifier($issuerId))
    $purposes = [OidCollection]::new()
    [void]$purposes.Add([Oid]::new('1.3.6.1.5.5.7.3.1'))
    $leaf.CertificateExtensions.Add([X509EnhancedKeyUsageExtension]::new($purposes, $false))
    $san = [SubjectAlternativeNameBuilder]::new()
    $san.AddDnsName('downwind.test')
    $leaf.CertificateExtensions.Add($san.Build())

    $from = [DateTimeOffset]::Parse('2024-01-01T00:00:00Z')
    $until = [DateTimeOffset]::Parse('2040-01-01T00:00:00Z')
    $expired = [DateTimeOffset]::Parse('2025-01-01T00:00:00Z')
    $issuerCert = $issuer.CreateSelfSigned($from, $until)
    try {
        New-Item -ItemType Directory -Path $Destination | Out-Null
        [IO.File]::WriteAllText((Join-Path $Destination 'ca.pem'), $issuerCert.ExportCertificatePem())
        [IO.File]::WriteAllText((Join-Path $Destination 'server-key.pem'), $serverKey.ExportPkcs8PrivateKeyPem())
        foreach ($name in @('server', 'expired')) {
            $end = if ($name -eq 'expired') { $expired } else { $until }
            $cert = $leaf.Create($issuerCert, $from, $end, [RandomNumberGenerator]::GetBytes(16))
            try {
                [IO.File]::WriteAllText((Join-Path $Destination "$name.pem"), $cert.ExportCertificatePem())
            } finally { $cert.Dispose() }
        }
    } finally { $issuerCert.Dispose() }
} finally {
    $serverKey.Dispose()
    $issuerKey.Dispose()
}
