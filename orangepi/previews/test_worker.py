import io
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from PIL import Image

import worker


def jpeg(width):
    output = io.BytesIO()
    Image.effect_noise((width, 960), 60).save(output, "JPEG")
    return output.getvalue()


class PreviewTests(unittest.TestCase):
    def setUp(self):
        worker.cache.clear()
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.folder = Path(directory.name)
        self.path = self.folder / "42.jpg"
        self.original = jpeg(640)
        self.path.write_bytes(self.original)
        self.index = worker.scan(self.folder, {})

    def request(self, body, status=200):
        env = dict(PATH_INFO="/api/v1/manga/42/thumbnail", QUERY_STRING="preview=320",
                   HTTP_COOKIE="session=test", HTTP_AUTHORIZATION="Bearer test")
        with patch("worker.HTTPConnection") as client:
            conn = client.return_value
            response = conn.getresponse.return_value
            response.status = status
            response.getheader.side_effect = {"Content-Type": "image/jpeg"}.get
            response.read.return_value = body
            result = []
            data = worker.application(env, lambda *args: result.extend(args))
            conn.request.assert_called_once_with(
                "GET", env["PATH_INFO"] + "?preview=320",
                headers={"Cookie": "session=test", "Authorization": "Bearer test"})
            return result[0], b"".join(data)

    def test_hit(self):
        status, data = self.request(self.original)
        self.assertEqual(status, "200 OK")
        self.assertLess(len(data), len(self.original))
        with Image.open(io.BytesIO(data)) as image:
            self.assertEqual((image.format, image.size), ("WEBP", (320, 480)))

    def test_denied(self):
        for status in [401, 403, 404, 302]:
            self.assertEqual(self.request(self.original, status), ("502 Bad Gateway", b""))

    def test_changed_and_removed(self):
        changed = jpeg(400)
        self.assertEqual(self.request(changed)[1], changed)
        self.path.unlink()
        worker.scan(self.folder, self.index)
        self.assertFalse(worker.cache)

    def test_skip(self):
        self.assertIsNone(worker.preview(jpeg(200)))
        with patch("worker.preview") as convert:
            worker.scan(self.folder, self.index)
            convert.assert_not_called()
