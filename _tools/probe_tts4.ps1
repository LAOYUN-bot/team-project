$ErrorActionPreference = "Continue"
Add-Type -AssemblyName System.Speech
$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
foreach ($v in $synth.GetInstalledVoices()) {
  Write-Output ("voice: " + $v.VoiceInfo.Name + " enabled=" + $v.Enabled + " culture=" + $v.VoiceInfo.Culture.Name)
}
$out = "C:\Users\Lenovo\Desktop\团队项目实训\docs\assets\video\audio\probe4.wav"
try {
  $zh = $synth.GetInstalledVoices() | Where-Object { $_.VoiceInfo.Culture.Name -like "zh-*" } | Select-Object -First 1
  Write-Output ("picked: " + $zh.VoiceInfo.Name)
  $synth.SelectVoice($zh.VoiceInfo.Name)
  Write-Output "select ok"
} catch { Write-Output ("select failed: " + $_.Exception.Message) }
try {
  $synth.SetOutputToWaveFile($out)
  $synth.Speak("测试中文语音")
  $synth.SetOutputToNull()
  Write-Output ("bytes=" + (Get-Item -LiteralPath $out).Length)
} catch { Write-Output ("speak failed: " + $_.Exception.Message) }
