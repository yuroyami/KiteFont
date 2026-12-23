"""Writes kitefont/testResources@jvm/shaping.txt: the glyphs and places that HarfBuzz gives the test words.

Needs `hb-shape` (HarfBuzz 14.4 or later). Run it from the root of the repository: python3 tools/gen_shaping.py
"""
import pathlib
import subprocess
import tempfile

ROOT = pathlib.Path("kitefont/testResources@jvm")

WORDS = {
    "NotoSerif-Regular.otf": ["AVATAR", "Total", "office", "Yes,", "P.S.", "12:30", "été", "Ωmega", "Привет"],
    "NotoNaskhArabic-Regular.otf": ["سلام", "العربية", "مُحَمَّد", "بِسْمِ", "المبيعات"],
    "NotoSerifHebrew-Regular.otf": ["שלום", "מכירות", "בְּרֵאשִׁית", "אוֹת"],
    "NotoSerifDevanagari-Regular.otf": ["सत्य", "कि", "हिन्दी", "कर्म", "क्षत्रिय", "तापमान"],
    "NotoSerifBengali-Regular.otf": ["বাংলা", "কর্ম", "স্ত্রী"],
    "NotoSerifTamil-Regular.otf": ["தமிழ்", "கொடு", "வெப்பநிலை"],
    "NotoSerifThai-Regular.otf": ["ภาษาไทย", "น้ำ", "ที่นี่"],
    "NotoSerifKhmer-Regular.otf": ["ខ្មែរ", "ភាសា", "ស្ត្រី"],
    "NotoSerifMalayalam-Regular.otf": ["ക്ര", "പ്യൂ", "മലയാളം"],
    "NotoSerifSinhala-Regular.otf": ["ලංකාව", "සිංහල"],
    "NotoSerifTelugu-Regular.otf": ["ధర్మం", "తెలుగు"],
    "NotoSerifArmenian-Regular.otf": ["զջ", "Հայերեն"],
    "NotoSerifMyanmar-Regular.otf": ["မြန်မာ", "ကြောင့်", "ဘာသာ"],
}


def main():
    version = subprocess.run(["hb-shape", "--version"], capture_output=True, text=True, check=True).stdout.split("\n")[0]
    out = [f"# {version}. Each line: font, word, glyphs from the left as id@dx,dy+advance in font units."]
    for font, words in WORDS.items():
        with tempfile.NamedTemporaryFile("w", suffix=".txt", encoding="utf-8") as text:
            text.write("\n".join(words) + "\n")
            text.flush()
            run = subprocess.run(
                ["hb-shape", "--no-glyph-names", "--no-clusters", f"--text-file={text.name}", str(ROOT / "fonts" / font)],
                capture_output=True, text=True, check=True,
            )
        for word, line in zip(words, run.stdout.splitlines(), strict=True):
            out.append(f"{font}\t{word}\t{line.strip()[1:-1]}")
    (ROOT / "shaping.txt").write_text("\n".join(out) + "\n", encoding="utf-8")


main()
