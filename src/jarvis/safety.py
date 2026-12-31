"""What needs the user's yes, and what is never typed.

Pure functions without imports from `ultron`, so the PC and browser tools can share
one list and the tests need no Windows and no mouse.
"""

from __future__ import annotations

import re

_WORDS = (
    # English
    "delete|remove|erase|discard|format|uninstall|install|update now|send|reply|forward|post|publish|submit|share|"
    "comment|tweet|buy|pay|purchase|order|checkout|check out|book now|donate|subscribe|unsubscribe|transfer|withdraw|"
    "deposit|confirm|empty recycle|reset|restore|sign out|log ?out|shut ?down|restart|turn off|disable|allow|grant|"
    "accept|agree|authori[sz]e|approve|run|execute|"
    # Spanish, Portuguese, French, German, Italian
    "enviar|publicar|comprar|pagar|eliminar|borrar|excluir|apagar|aceptar|aceitar|confirmar|responder|compartir|"
    "compartilhar|envoyer|publier|acheter|payer|supprimer|accepter|confirmer|repondre|répondre|partager|"
    "senden|veröffentlichen|kaufen|bezahlen|löschen|entfernen|akzeptieren|bestätigen|antworten|teilen|"
    "invia|pubblica|acquista|paga|elimina|accetta|conferma|rispondi|condividi"
)
# "close" only as the whole label: the browser's own Close shuts every tab.
_RISKY = re.compile(rf"(?<!\w)({_WORDS})(?!\w)|^close( tab| window)?$", re.I)
_LATIN = re.compile(r"[a-z]", re.I)


def risky(label: str) -> bool:
    """Could a click on this send, post, buy, delete or allow something?

    A label in another alphabet cannot be judged by the list above, so it counts as
    risky: asking once too often is the safer mistake.
    """
    label = (label or "").strip()
    if _RISKY.search(label):
        return True
    return any(c.isalpha() for c in label) and not _LATIN.search(label)


_TERMINAL_APP = re.compile(
    r"\b(cmd|command prompt|powershell|pwsh|terminal|wt|bash|wsl|ubuntu|debian|regedit|registry editor|"
    r"run dialog|mshta|wscript|cscript|python|node)\b",
    re.I,
)
_TERMINAL_CLASS = {
    "consolewindowclass",
    "cascadia_hosting_window_class",
    "mintty",
    "pseudoconsolewindow",
}


def is_terminal_app(name: str) -> bool:
    return bool(_TERMINAL_APP.search(name or ""))


def runs_commands(window_class: str, title: str) -> bool:
    """Is this a window where typed text can run as a command?"""
    cls, title = (window_class or "").lower(), (title or "").strip().lower()
    if cls in _TERMINAL_CLASS:
        return True
    if cls == "#32770" and title == "run":
        return True
    # The Start menu and its search box start programs with arguments.
    return cls == "windows.ui.core.corewindow" and title in {
        "search",
        "start",
        "cortana",
    }


SECRET_FIELD = re.compile(
    r"pass(word|code|phrase)|\bpin\b|\botp\b|one[- ]time|verification code|security code|\bcv[vc]2?\b|card number",
    re.I,
)


def card_like(text: str) -> bool:
    """Does the text hold a valid payment card number (13-19 digits, Luhn)?"""
    for found in re.finditer(r"(?<!\d)\d(?:[ -]?\d){12,18}(?!\d)", text or ""):
        digits = [int(c) for c in found.group() if c.isdigit()]
        total = 0
        for i, d in enumerate(reversed(digits)):
            total += d if i % 2 == 0 else (d * 2 - 9 if d > 4 else d * 2)
        if total % 10 == 0 and any(digits):
            return True
    return False
