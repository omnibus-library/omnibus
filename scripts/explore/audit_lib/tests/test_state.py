"""Reading per-user state from the instance, through a fake client."""

from __future__ import annotations

import unittest
from typing import Any

from ..state import ActorState


class WishlistClient:
    """Answers `GET /api/wishlists` with canned rows and records every path read."""

    user_id = 7

    def __init__(self, rows: list[dict[str, Any]]) -> None:
        self.rows = rows
        self.paths: list[str] = []

    def get_json(self, path: str, default: Any = None) -> Any:
        self.paths.append(path)
        return self.rows if path == "/api/wishlists" else default


class WishlistTests(unittest.TestCase):
    def test_wishlist_reads_the_actors_own_list_from_the_wishlists_route(self) -> None:
        rows = [
            {"book": {"unique_identifier": "u-newer", "title": "Newer"}, "added_at": 200, "wanted_by": [], "holdings": []},
            {"book": {"unique_identifier": "u-older", "title": "Older"}, "added_at": 100, "wanted_by": [], "holdings": []},
        ]
        client = WishlistClient(rows)

        uuids = ActorState(client, "agent-1").wishlist()  # type: ignore[arg-type]

        self.assertEqual(uuids, ["u-newer", "u-older"])
        self.assertEqual(client.paths, ["/api/wishlists"])


if __name__ == "__main__":
    unittest.main()
