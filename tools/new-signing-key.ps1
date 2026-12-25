# Kanae の署名鍵を作り、クリップボードに入れる。画面にもファイルにも出さない。
# 貼り先は、GitHub の Secrets の KANAE_SIGNING_KEY と、控えを置くパスワード管理アプリ。
$rsa = New-Object Security.Cryptography.RSACng 3072
$request = New-Object Security.Cryptography.X509Certificates.CertificateRequest 'CN=Kanae', $rsa, ([Security.Cryptography.HashAlgorithmName]::SHA256), ([Security.Cryptography.RSASignaturePadding]::Pkcs1)
$certificate = $request.CreateSelfSigned([DateTimeOffset]::Now.AddDays(-1), [DateTimeOffset]::Now.AddYears(100))
[Convert]::ToBase64String($certificate.Export('Pfx', 'kanae')) | Set-Clipboard
