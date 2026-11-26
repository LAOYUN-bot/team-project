$ErrorActionPreference = "Continue"
$outDir = "C:\Users\Lenovo\Desktop\团队项目实训\docs\assets\video\audio"
$v = New-Object -ComObject SAPI.SpVoice
$voices = $v.GetVoices()
foreach ($i in 0, 1, 2) {
  $tok = $voices.Item($i)
  $v.Voice = $tok
  $out = Join-Path $outDir ("probe_voice{0}.wav" -f $i)
  if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Force }
  $s = New-Object -ComObject SAPI.SpFileStream
  try {
    $s.Open($out, [int]3, [bool]$false)
    $v.AudioOutputStream = $s
    $text = if ($i -eq 0) { "测试中文语音" } else { "hello test voice" }
    $v.Speak($text) | Out-Null
    $s.Close()
    Write-Output ("voice " + $i + " " + $tok.GetDescription() + " OK bytes=" + (Get-Item -LiteralPath $out).Length)
  } catch {
    Write-Output ("voice " + $i + " FAIL HR=0x" + ('{0:X}' -f $_.Exception.HResult) + " " + $_.Exception.Message)
    try { $s.Close() } catch {}
  }
}
