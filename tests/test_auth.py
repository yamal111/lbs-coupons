"""Run against an isolated instance. Uses Python standard library."""
import json
import os
import unittest
import urllib.error
import urllib.request

BASE = os.getenv("TEST_URL", "http://127.0.0.1:18086")

class AccessTests(unittest.TestCase):
    def test_guest_can_discover_but_cannot_administer(self):
        with urllib.request.urlopen(BASE + "/api/me", timeout=5) as response:
            self.assertEqual(json.load(response)["role"], "GUEST")
        with self.assertRaises(urllib.error.HTTPError) as error:
            urllib.request.urlopen(BASE + "/api/admin/campaigns", timeout=5)
        self.assertEqual(error.exception.code, 401)
        error.exception.close()

    def test_mutating_request_requires_app_header(self):
        request = urllib.request.Request(BASE + "/api/logout", b"{}", {"Content-Type": "application/json"})
        with self.assertRaises(urllib.error.HTTPError) as error:
            urllib.request.urlopen(request, timeout=5)
        self.assertEqual(error.exception.code, 403)
        error.exception.close()

if __name__ == "__main__":
    unittest.main()
