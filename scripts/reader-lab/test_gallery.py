import io
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from PIL import Image

from gallery import Gallery, resize
from prepare import sample


class ReaderLabTest(unittest.TestCase):
    def test_webp_bounds_and_original_preserved(self):
        buf = io.BytesIO()
        image = Image.effect_noise((960, 1440), 80)
        image.save(buf, format='PNG')
        data = buf.getvalue()
        for width in (320, 480):
            result, mime = resize(data, 'image/png', width)
            self.assertEqual(mime, 'image/webp')
            self.assertLess(len(result), len(data))
            with Image.open(io.BytesIO(result)) as cover:
                self.assertEqual(cover.size, (width, width * 3 // 2))
                cover.load()
        self.assertEqual(data, buf.getvalue())

    def test_small_and_animated_inputs_keep_original_bytes(self):
        for width, animated in [(128, False), (640, True)]:
            stream = io.BytesIO()
            frames = [Image.new('RGB', (width, 64), c) for c in ('red', 'blue')]
            frames[0].save(stream, format='GIF', save_all=animated, append_images=frames[1:])
            original = stream.getvalue()
            self.assertEqual(resize(original, 'image/gif', 320), (original, 'image/gif'))

    def test_cache_is_partitioned(self):
        cache = Gallery(['/sample'], 0, True)
        with patch('gallery.fetch', side_effect=[(b'one', 'image/png'), (b'two', 'image/png')]) as fetch:
            self.assertEqual(cache.get('a', 0)[0], b'one')
            self.assertEqual(cache.get('a', 0)[0], b'one')
            self.assertEqual(cache.get('b', 0)[0], b'two')
            self.assertEqual(fetch.call_count, 2)

    def test_preparation_refuses_existing_destination(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder)
            with self.assertRaises(FileExistsError):
                sample(path, path / 'missing.csv', path)


if __name__ == '__main__':
    unittest.main()
