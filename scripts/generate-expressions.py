"""Generate the emoji and kaomoji palette assets.

Usage:
    python3 scripts/generate-expressions.py EMOJI_TEST_TXT MOZC_EMOTICON_DIR

EMOJI_TEST_TXT is Unicode's emoji-test.txt (https://unicode.org/Public/emoji/16.0/emoji-test.txt).
MOZC_EMOTICON_DIR holds Mozc's emoticon.tsv and categorized.tsv (src/data/emoticon).
The output goes to app/src/main/assets/expressions/.
"""

import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUTPUT = ROOT / "app/src/main/assets/expressions"

# Unicode groups in their standard order; the component group only holds skin tone and hair swatches.
EMOJI_GROUPS = {
    "Smileys & Emotion": "SMILEYS",
    "People & Body": "PEOPLE",
    "Animals & Nature": "NATURE",
    "Food & Drink": "FOOD",
    "Travel & Places": "TRAVEL",
    "Activities": "ACTIVITIES",
    "Objects": "OBJECTS",
    "Symbols": "SYMBOLS",
    "Flags": "FLAGS",
}
SKIN_TONE = "skin tone"

# A short list of everyday faces shown first; Mozc's categories follow.
STAPLE_FACES = [
    "(´∀｀)", "(^_^)", "(≧▽≦)", "(・∀・)", "(￣▽￣)", "(´ω｀)", "(^-^)/", "ヽ(´▽｀)/",
    "(*´ω｀*)", "(๑˃̵ᴗ˂̵)", "(笑)", "(^^;)", "(・・?)", "(｀・ω・´)", "(´・ω・`)", "(T_T)",
    "(；ω；)", "m(_ _)m", "( ˘ω˘ )", "(ﾉД`)",
]
# Mozc marks only a couple of faces as SURPRISE, so they join OTHER.
FACE_CATEGORIES = ["SMILE", "SADNESS", "SWEAT", "DISPLEASURE", "OTHER"]


def read_emoji(path: pathlib.Path) -> dict[str, list[str]]:
    """Fully qualified emoji per group, without skin tone variants."""
    groups: dict[str, list[str]] = {key: [] for key in EMOJI_GROUPS.values()}
    current = None
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("# group:"):
            current = EMOJI_GROUPS.get(line.split(":", 1)[1].strip())
            continue
        if current is None or not line or line.startswith("#"):
            continue
        fields, _, comment = line.partition("#")
        if "; fully-qualified" not in fields or SKIN_TONE in comment:
            continue
        emoji = "".join(chr(int(code, 16)) for code in fields.split(";")[0].split())
        groups[current].append(emoji)
    return groups


def read_faces(directory: pathlib.Path) -> list[tuple[str, str]]:
    """Kaomoji with one category each, in Mozc's order, without duplicates."""
    seen = set(STAPLE_FACES)
    faces = [("STAPLE", face) for face in STAPLE_FACES]
    rows: list[tuple[str, str]] = []
    for line in (directory / "emoticon.tsv").read_text(encoding="utf-8").splitlines()[1:]:
        fields = line.split("\t")
        categories = fields[2].split() if len(fields) > 2 else []
        rows.append((fields[0], categories[0] if categories else "OTHER"))
    for line in (directory / "categorized.tsv").read_text(encoding="utf-8").splitlines():
        if line.startswith("#") or not line.strip():
            continue
        fields = line.split("\t")
        rows.append((fields[0], fields[1] if len(fields) > 1 and fields[1] else "OTHER"))
    for face, category in rows:
        face = face.strip()
        if not face or face in seen:
            continue
        seen.add(face)
        faces.append((category if category in FACE_CATEGORIES else "OTHER", face))
    order = ["STAPLE"] + FACE_CATEGORIES
    return sorted(faces, key=lambda item: order.index(item[0]))


def main() -> None:
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    emoji = read_emoji(pathlib.Path(sys.argv[1]))
    faces = read_faces(pathlib.Path(sys.argv[2]))
    OUTPUT.mkdir(parents=True, exist_ok=True)
    (OUTPUT / "emoji.tsv").write_text(
        "".join(f"{group}\t{' '.join(items)}\n" for group, items in emoji.items()), encoding="utf-8")
    (OUTPUT / "kaomoji.tsv").write_text(
        "".join(f"{category}\t{face}\n" for category, face in faces), encoding="utf-8")
    counts = ", ".join(f"{group} {len(items)}" for group, items in emoji.items())
    print(f"emoji: {sum(map(len, emoji.values()))} ({counts}); kaomoji: {len(faces)}")


if __name__ == "__main__":
    main()
