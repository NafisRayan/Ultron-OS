"""The JARVIS half of the assistant: chat, tools and data screens (`/api/*`).

This package never imports `ultron` directly. Everything it needs from Ultron
goes through `bridge.py`, so it also runs on its own (`python -m jarvis`).
"""
