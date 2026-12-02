@echo off
cd /d "%~dp0"
python -m pip install --quiet flask mss pyautogui pillow
python pc_remote.py
pause
