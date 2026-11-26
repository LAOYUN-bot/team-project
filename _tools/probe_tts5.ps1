$ErrorActionPreference = "Continue"
$v = New-Object -ComObject SAPI.SpVoice
$v.Voice = $v.GetVoices().Item(0)
$v.Rate = -1
$out = "C:\Users\Lenovo\Desktop\团队项目实训\docs\assets\video\audio\probe5.wav"
foreach ($fmt in 22, 18, 17, 20, 19, 21) {
  if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Force }
  $s = New-Object -ComObject SAPI.SpFileStream
  try {
    $s.Format.Type = $fmt
    $s.Open($out, [int]3, [bool]$false)
    $v.AudioOutputStream = $s
    $v.Speak("测试中文语音，第二句。") | Out-Null
    $s.Close()
    Write-Output ("fmt " + $fmt + " OK bytes=" + (Get-Item -LiteralPath $out).Length)
  } catch {
    Write-Output ("fmt " + $fmt + " FAIL HR=0x" + ('{0:X}' -f $_.Exception.HResult))
    try { $s.Close() } catch {}
  }
}
