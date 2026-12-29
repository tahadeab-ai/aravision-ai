"""Private CPU research index for the semantic probe. Never stores passage text.

Use one connection per worker. Pass a *complete* snapshot to sync, including
unchanged pages. A cancelled run can be resumed with the same snapshot.
"""
import hashlib
import heapq
import json
import math
import sqlite3
import struct
import unicodedata
from dataclasses import dataclass

from metrics import check
from retrieval import unit


@dataclass(frozen=True)
class Page:
    document: str
    page_id: str
    ocr_revision: str
    text: str
    active: bool
    private: bool

    @property
    def key(self):
        return self.document, self.page_id


def digest(parts):
    return hashlib.sha256(json.dumps(parts, ensure_ascii=False).encode()).hexdigest()


class Index:
    def __init__(self, path, model_revision, dimension=384, normalization="nfc-v1"):
        check(isinstance(model_revision, str) and model_revision.strip(), "Missing model revision")
        check(type(dimension) is int and 0 < dimension <= 4096, "Invalid dimension")
        self.layout = struct.Struct(f"<{dimension}f")
        self.signature = digest([model_revision, dimension, normalization])
        self.db = sqlite3.connect(path)
        self.db.execute("PRAGMA secure_delete=ON")
        self.db.execute("""CREATE TABLE IF NOT EXISTS chunks(
            doc TEXT, page TEXT, signature TEXT, fingerprint TEXT, vector BLOB,
            PRIMARY KEY(doc,page)) WITHOUT ROWID""")
        self.db.execute("""CREATE TEMP TABLE snapshot(
            doc TEXT, page TEXT, fingerprint TEXT, PRIMARY KEY(doc,page)) WITHOUT ROWID""")

    def close(self):
        self.db.close()

    def vector(self, values):
        check(len(values) == self.layout.size // 4, "Wrong embedding dimension")
        return unit(list(values))

    def sync(self, pages, encode, cancelled=lambda: False, progress=lambda done, total: None, rebuild=False):
        """Invalidate stale rows before encoding, then checkpoint each completed page."""
        pending = {}
        with self.db:
            self.db.execute("DELETE FROM snapshot")
            for page in pages:
                check(all(isinstance(x, str) and x.strip() for x in (*page.key, page.ocr_revision)),
                      "Missing stable page identity")
                check(type(page.private) is bool and type(page.active) is bool, "Invalid visibility")
                text = unicodedata.normalize("NFC", page.text)
                eligible = page.active and not page.private and text.strip()
                fingerprint = digest([page.ocr_revision, text]) if eligible else None
                try:
                    self.db.execute("INSERT INTO snapshot VALUES(?,?,?)", (*page.key, fingerprint))
                except sqlite3.IntegrityError as exc:
                    raise ValueError("Duplicate page") from exc
                if eligible:
                    pending[page.key] = (fingerprint, text)
            if rebuild:
                self.db.execute("DELETE FROM chunks")
            self.db.execute("""DELETE FROM chunks WHERE signature<>? OR NOT EXISTS(
                SELECT 1 FROM snapshot s WHERE s.doc=chunks.doc AND s.page=chunks.page
                AND s.fingerprint=chunks.fingerprint)""", (self.signature,))
            for key in self.db.execute("SELECT doc,page FROM chunks"):
                del pending[key]
        progress(0, len(pending))
        for done, (key, (fingerprint, text)) in enumerate(pending.items(), 1):
            if cancelled():
                return False
            blob = self.layout.pack(*self.vector(encode(text)))
            if cancelled():
                return False
            with self.db:
                self.db.execute("INSERT INTO chunks VALUES(?,?,?,?,?)", (*key, self.signature, fingerprint, blob))
            progress(done, len(pending))
        return True

    def search(self, query, allowed, limit=5):
        """Require a current caller-supplied visibility/scope set. Stream vectors in O(k) space."""
        check(type(limit) is int and limit > 0, "Invalid limit")
        vector = self.vector(query)

        def candidates():
            rows = self.db.execute("SELECT doc,page,vector FROM chunks WHERE signature=?", (self.signature,))
            for doc, page, blob in rows:
                if (doc, page) not in allowed:
                    continue
                score = math.fsum(a * b for a, b in zip(vector, self.layout.unpack(blob)))
                yield (doc, page), score

        return heapq.nsmallest(limit, candidates(), key=lambda item: (-item[1], item[0]))
