$ErrorActionPreference = "Stop"
$v = New-Object -ComObject SAPI.SpVoice
$v.Voice = $v.GetVoices().Item(0)
$out = "C:\Users\Lenovo\Desktop\团队项目实训\docs\assets\video\audio\probe_tts.wav"
if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Force }
$s = New-Object -ComObject SAPI.SpFileStream
try {
  $s.Open($out, [int]3, [bool]$false)
  Write-Output "open ok"
  $v.AudioOutputStream = $s
  $v.Speak("测试中文语音") | Out-Null
  $s.Close()
  Write-Output ("bytes=" + (Get-Item -LiteralPath $out).Length)
} catch {
  Write-Output ("ERR: " + $_.Exception.Message + " HR=0x" + ('{0:X}' -f $_.Exception.HResult))
}
