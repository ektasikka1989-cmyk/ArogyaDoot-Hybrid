@echo off
rem ArogyaDoot Hybrid: Ask SOP question run on the phone (36 questions, tools\eval\hybrid_sop).
rem 1) pushes the questions, 2) you press the button in the app, 3) this pulls the answers back.
setlocal
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "PKG=com.arogyadoot.hybrid"
set "HERE=%~dp0"
set "DEV=/sdcard/Android/data/%PKG%/files"
"%ADB%" get-state 1>nul 2>nul || (echo No phone found. Connect by USB and allow USB debugging. & goto :end)
"%ADB%" shell mkdir -p %DEV%
"%ADB%" shell rm -f %DEV%/sop_eval_answers.jsonl
"%ADB%" push "%HERE%sop_eval_questions.txt" %DEV%/sop_eval_questions.txt || goto :end
echo.
echo Questions copied to the phone. Now on the phone:
echo   - Choose Local first (offline test) or Cloud first (cloud test) in Settings, as agreed.
echo   - Open AI (the sparkles button) - Advanced (testing) - "Run Ask SOP question file".
echo   - Keep the phone plugged in and the screen on. About 1-2 minutes per question.
echo When it says "Done: 36 answers", come back here.
pause
"%ADB%" pull %DEV%/sop_eval_answers.jsonl "%HERE%sop_eval_answers_%RANDOM%.jsonl"
dir /b "%HERE%sop_eval_answers_*.jsonl"
:end
endlocal
pause
