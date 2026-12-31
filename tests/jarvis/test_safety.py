import pytest

from jarvis import safety


@pytest.mark.parametrize(
    "label",
    [
        "Send",
        "Reply all",
        "Share",
        "Place order",
        "Confirm",
        "Sign out",
        "Close",
        "Enviar",
        "Löschen",
        "Répondre",
        "পাঠান",
        "发送",
        "Run",
    ],
)
def test_asks_first(label):
    assert safety.risky(label)


@pytest.mark.parametrize(
    "label",
    [
        "7",
        "Plus",
        "Equals",
        "File",
        "Next",
        "12 comments",
        "Postcode",
        "Close menu",
        "",
        "+",
        "Facebook",
    ],
)
def test_harmless_labels_do_not_ask(label):
    assert not safety.risky(label)


def test_terminals():
    terminals = ["cmd", "Windows PowerShell", "windows terminal", "Git Bash", "regedit"]
    assert all(map(safety.is_terminal_app, terminals))
    assert not any(
        map(safety.is_terminal_app, ["calculator", "edge", "notepad", "command center"])
    )
    assert safety.runs_commands("CASCADIA_HOSTING_WINDOW_CLASS", "x")
    assert safety.runs_commands("#32770", "Run")
    assert not safety.runs_commands("#32770", "Save as")
    assert not safety.runs_commands("Notepad", "Run")


def test_card_numbers():
    assert safety.card_like("my card 4111 1111 1111 1111 ok")
    assert safety.card_like("4111-1111-1111-1111")
    assert not safety.card_like("4111 1111 1111 1112")
    assert not safety.card_like("+880 1711 123456")
    assert not safety.card_like("0000000000000000")
