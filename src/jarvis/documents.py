"""Uploaded documents: text extraction, chunks and search."""

from __future__ import annotations

import io
import json
import re
from typing import Any

from jarvis import db, llm

MAX_PDF = 10_000_000
MAX_TEXT = 400_000
MAX_CHARS = 200_000
MAX_ATTACHMENT = 2_000_000
TEXT_EXT = re.compile(
    r"\.(txt|md|markdown|json|csv|tsv|xml|yaml|yml|toml|ini|log|html|css|js|jsx|ts|tsx|mjs|cjs|py|rb|go|rs"
    r"|java|kt|c|h|cpp|hpp|cs|php|sh|ps1|sql|swift|dart|lua|r|vue|svelte)$",
    re.I,
)


def is_pdf(name: str, mime: str) -> bool:
    return mime == "application/pdf" or name.lower().endswith(".pdf")


def extract(name: str, mime: str, raw: bytes) -> str:
    if is_pdf(name, mime):
        import pdfplumber  # the PDF reader Ultron already uses

        try:
            with pdfplumber.open(io.BytesIO(raw)) as pdf:
                pages = [page.extract_text() or "" for page in pdf.pages]
        except Exception as exc:
            raise ValueError("Could not read this PDF. It may be damaged.") from exc
        text = "\n\n".join(pages).strip()
        if not text:
            raise ValueError("This PDF has no text in it. It may be a scan.")
        return text
    if mime.startswith("text/") or mime == "application/json" or TEXT_EXT.search(name):
        return raw.decode("utf-8-sig", "replace").strip()
    raise ValueError("Unsupported file type. Use text, code, JSON or PDF files.")


def chunks(text: str, size: int = 1000, overlap: int = 100) -> list[str]:
    """About 1000 characters each, cut at the end of a sentence when possible."""
    text = " ".join(text.split())
    out, start = [], 0
    while start < len(text):
        end = min(start + size, len(text))
        if end < len(text):
            piece = text[start:end]
            cut = max(piece.rfind(mark) for mark in (". ", "! ", "? "))
            if cut > size * 0.5:
                end = start + cut + 1
        out.append(text[start:end].strip())
        if end >= len(text):
            break
        start = end - overlap
    return out


def add(
    name: str, mime: str, text: str, project_id: int | None = None
) -> dict[str, Any]:
    pieces = chunks(text)
    vectors: list[list[float]] | None = []
    for i in range(0, len(pieces), 64):
        batch = llm.embed(pieces[i : i + 64])
        if batch is None:
            vectors = None
            break
        vectors += batch
    with db.tx() as con:
        doc = con.execute(
            "INSERT INTO jv_documents (name, mime, project_id, size, created) VALUES (?,?,?,?,?)",
            (name, mime or "text/plain", project_id, len(text), db.now()),
        ).lastrowid
        con.executemany(
            "INSERT INTO jv_chunks (document_id, content, embedding) VALUES (?,?,?)",
            [
                (doc, p, json.dumps(vectors[i]) if vectors else None)
                for i, p in enumerate(pieces)
            ],
        )
    return {"id": doc, "chunks": len(pieces)}


def listing() -> list[dict[str, Any]]:
    found = db.rows(
        "SELECT d.*, (SELECT COUNT(*) FROM jv_chunks c WHERE c.document_id=d.id) n"
        " FROM jv_documents d ORDER BY id DESC"
    )
    return [
        {
            "id": r["id"],
            "name": r["name"],
            "mime": r["mime"],
            "projectId": r["project_id"],
            "size": r["size"],
            "createdAt": db.iso(r["created"]),
            "chunkCount": r["n"],
        }
        for r in found
    ]


def text_of(doc_id: int) -> str:
    found = db.rows(
        "SELECT content FROM jv_chunks WHERE document_id=? ORDER BY id", doc_id
    )
    return "\n\n".join(r["content"] for r in found)


def remove(doc_id: int) -> bool:
    if not db.delete("jv_documents", doc_id):
        return False
    db.run("DELETE FROM jv_chunks WHERE document_id=?", doc_id)
    return True


def search(
    query: str, k: int = 5, project_id: int | None = None
) -> list[dict[str, Any]]:
    """By meaning when there is an embeddings model, else by words. Documents
    without a project are always searched; a project's only inside it."""
    query = query.strip()
    if not query:
        return []
    found = db.rows(
        "SELECT c.document_id, d.name, c.content, c.embedding FROM jv_chunks c"
        " JOIN jv_documents d ON d.id=c.document_id WHERE d.project_id IS NULL OR d.project_id=?",
        project_id,
    )
    scored: list[tuple[float, dict[str, Any]]] = []
    if any(r["embedding"] for r in found) and (vector := llm.embed([query])):
        for r in found:
            score = llm.cosine(vector[0], db.loads(r["embedding"], []))
            if score > 0.2:
                scored.append((round(score, 3), r))
    if not scored:
        terms = [t for t in re.findall(r"\w+", query.lower()) if len(t) > 2] or [
            query.lower()
        ]
        for r in found:
            text = f"{r['name']} {r['content']}".lower()
            # Different words count most, repeats a little.
            score = sum(10 + min(text.count(t), 9) for t in terms if t in text)
            if score:
                scored.append((score, r))
    scored.sort(key=lambda x: -x[0])
    return [
        {
            "documentId": r["document_id"],
            "documentName": r["name"],
            "content": r["content"],
            "score": score,
        }
        for score, r in scored[:k]
    ]


def attachment(name: str, text: str, context_window: int) -> tuple[str, bool]:
    """The file as a block of the chat message, at most a quarter of the model's window."""
    room = max(2000, int(context_window * 0.25) * 4)
    cut = len(text) > room
    body = text[:room] + ("\n[… cut to fit the model]" if cut else "")
    return f"[Attached: {name}]\n{body}", cut
