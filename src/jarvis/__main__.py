"""`python -m jarvis`: this package alone, on this PC only."""

import argparse

import uvicorn

from jarvis.app import create_app


def main() -> None:
    parser = argparse.ArgumentParser(prog="jarvis")
    parser.add_argument("--port", type=int, default=8765)
    port = parser.parse_args().port
    print(f"Open http://127.0.0.1:{port}")
    uvicorn.run(create_app(), host="127.0.0.1", port=port, log_level="warning")


if __name__ == "__main__":
    main()
