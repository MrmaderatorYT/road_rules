#!/usr/bin/env python3
"""Rebuild the complete offline bank from the official HSC MVS PDFs.

Requirements: pip install -r tools/requirements-data.txt
The answer PDF is a scan: tools/extract_answer_key.py produces the reviewed
data/answer_key.json. This importer never guesses an answer or invents a question.
Run --prepare-only to extract questions/images, then run --reuse-extracted after
the answer key is available. Run --validate-only to check a shipped database.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sqlite3
from collections import defaultdict
from pathlib import Path
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data"
ASSETS = ROOT / "app/src/main/assets"
QUESTION_PDF = DATA / "sources/questions_2025_225.pdf"
ANSWER_PDF = DATA / "sources/answers_2025_225.pdf"
QUESTIONS_URL = "https://hsc.gov.ua/wp-content/uploads/2025/11/POLOTNO-NAKAZ_04_09_2025%20%281%29.pdf"
ANSWERS_URL = "https://hsc.gov.ua/wp-content/uploads/2025/11/Numer_-vidpovidej-do-nakazu.pdf"
SOURCE_PAGE = "https://hsc.gov.ua/index/poslugi/vidacha-posvidchennya-vodiya/pitannya-ta-ispit-z-pdr/"
EXPECTED_QUESTION_SHA = "1aa8cb2f95262d1d72a9ee63e82daa68f7a23f75fb627f2c986cb5bc20fe0cbf"
EXPECTED_ANSWER_SHA = "40d2db5467af027c3e806db51bba9517be2e8487a8ad2d22a2bebf8c3830ccc6"
REVIEWED_KEY_SHA = "81104397d678d8eeca04c117f89c3d1464f90bec9c7c388fe0fe49724c2e2c73"
EXPECTED_QUESTIONS = 2332
EXPECTED_TOPICS = 65
EXPECTED_PDF_IMAGES = 1173


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def verify_sources():
    for path, expected in [(QUESTION_PDF, EXPECTED_QUESTION_SHA), (ANSWER_PDF, EXPECTED_ANSWER_SHA)]:
        if not path.exists():
            raise ValueError(f"Missing source PDF: {path}. Download it from the official source page.")
        actual = sha256(path)
        if actual != expected:
            raise ValueError(f"Source changed: {path.name}: {actual}. Review the new edition before importing.")


def join_text(before, after):
    # A line break after a compound-word hyphen must not become an internal space.
    return before + ("" if before.endswith("-") else " ") + after


def is_page_number(char):
    # Some three-digit page numbers wrap their last digit into the question line
    # (for example page 106). Remove these characters BEFORE text line grouping.
    return (char.get("object_type") == "char" and "Calibri" in char.get("fontname", "")
            and abs(char.get("size", 0) - 11) < .1
            and char.get("top", 100) < 70 and 310 < char.get("x0", 0) < 345)


def extract_bank():
    import pdfplumber
    from pypdf import PdfReader

    topics, questions, image_records, captions = [], [], [], []
    topic = question = None
    mode = None
    with pdfplumber.open(QUESTION_PDF) as pdf:
        if len(pdf.pages) != 539:
            raise ValueError("Unexpected question PDF page count")
        for page_number, original_page in enumerate(pdf.pages, 1):
            header = "".join(c["text"] for c in original_page.chars if is_page_number(c)).strip()
            # The official PDF restarts its printed pagination at physical page
            # 464 (printed 443). source_page always records the physical PDF page.
            printed_page = page_number if page_number < 464 else page_number - 21
            assert header == (str(printed_page) if page_number > 1 else ""), (page_number, header)
            page = original_page.filter(lambda obj: not is_page_number(obj))
            lines = page.extract_text_lines()
            for line in lines:
                text = re.sub(r"\s+", " ", line["text"]).strip()
                bold = all("Bold" in c["fontname"] for c in line["chars"] if c["text"].strip())
                heading = re.match(r"^(\d+(?:\.\d+)?)\.\s*([А-ЯІЇЄҐA-Z].*)", text)
                if heading and text.upper() == text and re.search("[А-ЯІЇЄҐ]{3}", text):
                    topic = {"id": len(topics) + 1, "section": heading[1], "title": heading[2],
                             "source_page": page_number}
                    topics.append(topic)
                    question = None
                    mode = "topic"
                    continue
                start = re.match(r"^(\d+)\.\s*(\D.*)", text)
                # The official document contains a few question stems in regular
                # font; sequential official numbering identifies them reliably.
                expected = question["number"] + 1 if question else 1
                if start and topic and (bold or int(start[1]) == expected):
                    question = {"id": topic["id"] * 1000 + int(start[1]), "topic_id": topic["id"],
                                "section": topic["section"], "number": int(start[1]), "text": start[2],
                                "source_page": page_number, "image_path": None, "answers": [],
                                "_top": line["top"], "_positions": []}
                    questions.append(question)
                    mode = "question"
                elif question:
                    # These sign numbers are a graphic caption, not an answer.
                    if page_number == 253 and text == "5.34 5.53":
                        captions.append({"question_id": question["id"], "page": page_number,
                                         **{k: line[k] for k in ("x0", "x1", "top", "bottom")}})
                        continue
                    answer = re.match(r"^([1-5])\)\s*(.*)", text)
                    if question["section"] == "16.1" and question["number"] == 34:
                        answer = re.match(r"^([1-5])[).]\s*(.*)", text)
                    if answer:
                        question["answers"].append({"position": int(answer[1]), "text": answer[2]})
                        mode = "answer"
                    elif question["section"] == "45" and question["number"] == 16 and page_number == 446:
                        # The three answer numerals are small raster images rather
                        # than text; their visible order is 1), 2), 3).
                        question["answers"].append({"position": len(question["answers"]) + 1, "text": text})
                    elif mode == "answer":
                        question["answers"][-1]["text"] = join_text(question["answers"][-1]["text"], text)
                    elif mode == "question":
                        question["text"] = join_text(question["text"], text)
                elif mode == "topic":
                    topic["title"] = join_text(topic["title"], text)
                if question:
                    question["_positions"].append({"page": page_number, "text": text,
                                                   **{k: line[k] for k in ("x0", "x1", "top", "bottom")}})
            image_records.extend({"page": page_number, **{k: image[k] for k in
                                  ("x0", "x1", "top", "bottom", "name")}} for image in original_page.images)
            if page_number % 100 == 0:
                print(f"Read {page_number}/539 source pages", flush=True)
            original_page.close()

    validate_questions(topics, questions)
    assert len(image_records) == EXPECTED_PDF_IMAGES
    by_question = defaultdict(list)
    for record in image_records:
        position = (record["page"], record["top"])
        matching = [q for q in questions if (q["source_page"], q["_top"]) <= position]
        if not matching:
            raise ValueError(f"Unattached official image: {record}")
        owner = matching[-1]
        by_question[owner["id"]].append(record)
    reader = PdfReader(QUESTION_PDF)
    image_folder = ASSETS / "question_images"
    image_folder.mkdir(parents=True, exist_ok=True)
    diagram_manifest = []
    with pdfplumber.open(QUESTION_PDF) as pdf:
        for question in questions:
            records = by_question.get(question["id"], [])
            if not records:
                continue
            # The PDF stores 1), 2), 3) for section 45 / question 16 as
            # separate tiny images. The app already draws option numbers.
            numeral_names = {"Im40567", "Im40569", "Im40571"}
            figure_records = [r for r in records if r["name"] not in numeral_names]
            extra = [c for c in captions if c["question_id"] == question["id"]]
            if len(figure_records) == 1 and not extra:
                # Keep original embedded pixels, avoiding page-number overlays and
                # preserving small road signs at their full source resolution.
                embedded = reader.pages[figure_records[0]["page"] - 1].images["/" + figure_records[0]["name"]]
                # Use decoded format, not the resource suffix: some PDF objects
                # misleadingly use .jpg names for JPEG 2000 bytes.
                extension = {"JPEG": "jpg", "PNG": "png", "WEBP": "webp"}.get(embedded.image.format)
                if extension:
                    path = image_folder / f"q_{question['id']}.{extension}"
                    path.write_bytes(embedded.data)
                else:
                    # Android BitmapFactory cannot decode JPEG 2000 (.jp2).
                    # Convert its decoded pixels losslessly to portable PNG.
                    path = image_folder / f"q_{question['id']}.png"
                    embedded.image.convert("RGB").save(path)
            else:
                from PIL import Image
                # Multi-image figures include arrows/labels added in the PDF; render
                # the full figure bounds so relative positions are preserved.
                parts = []
                for page_number in sorted({r["page"] for r in figure_records}):
                    boxes = [r for r in figure_records + extra if r["page"] == page_number]
                    bbox = (min(r["x0"] for r in boxes), min(r["top"] for r in boxes),
                            max(r["x1"] for r in boxes), max(r["bottom"] for r in boxes))
                    parts.append(pdf.pages[page_number - 1].crop(bbox).to_image(resolution=180).original)
                image = Image.new("RGB", (max(i.width for i in parts), sum(i.height for i in parts)), "white")
                offset = 0
                for part in parts:
                    image.paste(part, (0, offset))
                    offset += part.height
                path = image_folder / f"q_{question['id']}.png"
                image.save(path)
            question["image_path"] = "question_images/" + path.name
            diagram_manifest.append({"question_id": question["id"], "image_path": question["image_path"],
                                     "source_images": records, "captions": extra, "sha256": sha256(path),
                                     "answer_numeral_images": [r["name"] for r in records if r["name"] in numeral_names]})
    # Complete JSON export is useful outside Android and allows a fast verified rebuild.
    for q in questions:
        q.pop("_top")
        q.pop("_positions")
    bank = {"questions_sha256": EXPECTED_QUESTION_SHA, "topics": topics, "questions": questions}
    write_json(DATA / "questions.json", bank)
    write_json(DATA / "question_manifest.json", {"topics": [
        {**t, "question_numbers": [q["number"] for q in questions if q["topic_id"] == t["id"]]}
        for t in topics]})
    write_json(DATA / "diagram_manifest.json", diagram_manifest)
    return bank


def validate_questions(topics, questions):
    assert len(topics) == EXPECTED_TOPICS, f"Expected 65 topics, got {len(topics)}"
    assert len(questions) == EXPECTED_QUESTIONS, f"Expected 2332 questions, got {len(questions)}"
    assert len({q["id"] for q in questions}) == len(questions), "Duplicate question identifiers"
    for topic in topics:
        numbers = [q["number"] for q in questions if q["topic_id"] == topic["id"]]
        assert numbers == list(range(1, len(numbers) + 1)), (topic, numbers)
    for q in questions:
        answers = q["answers"]
        assert 2 <= len(answers) <= 5, (q["section"], q["number"], answers)
        assert [a["position"] for a in answers] == list(range(1, len(answers) + 1)), q
        for text in [q["text"]] + [a["text"] for a in answers]:
            assert text.strip() and not text.isdigit() and "\ufffd" not in text, q
            # A question prefix inside an option indicates a missed question boundary.
            assert not re.search(r"\s\d{1,3}\. [А-ЯІЇЄҐ][а-яіїєґ]{2}", text), (q["id"], text)


def load_key():
    path = DATA / "answer_key.json"
    if not path.exists():
        raise ValueError("Missing data/answer_key.json. Extract and verify the official scanned answer table first.")
    if sha256(path) != REVIEWED_KEY_SHA:
        raise ValueError("Answer key differs from the visually reviewed edition. Review it before rebuilding.")
    key = json.loads(path.read_text(encoding="utf-8"))
    return key


def build_database(bank):
    validate_questions(bank["topics"], bank["questions"])
    if bank["questions_sha256"] != EXPECTED_QUESTION_SHA:
        raise ValueError("Question export belongs to another PDF")
    key = load_key()
    expected = {(q["section"], str(q["number"])) for q in bank["questions"]}
    actual = {(section, str(number)) for section, entries in key.items() for number in entries}
    assert expected == actual, {"missing_keys": sorted(expected - actual), "unknown_keys": sorted(actual - expected)}
    image_count = sum(q["image_path"] is not None for q in bank["questions"])
    metadata = {
        "source_title": "Головний сервісний центр МВС України — офіційні екзаменаційні питання та відповіді",
        "source_version": "Наказ ГСЦ МВС від 29.10.2025 № 225",
        "source_order": "225", "source_date": "2025-10-29", "checked_on": "2026-10-15",
        "source_page_url": SOURCE_PAGE, "questions_url": QUESTIONS_URL, "answers_url": ANSWERS_URL,
        "questions_sha256": EXPECTED_QUESTION_SHA, "answers_sha256": EXPECTED_ANSWER_SHA,
        "answer_key_sha256": sha256(DATA / "answer_key.json"),
        "question_count": str(len(bank["questions"])), "topic_count": str(len(bank["topics"])),
        "image_count": str(image_count), "source_image_count": str(EXPECTED_PDF_IMAGES),
        "answer_key_coverage": "2332/2332", "question_pdf_page_count": "539", "answer_pdf_page_count": "11",
        "content_version": "2025-10-29-225", "schema_version": "1", "language": "uk",
        "category_scope": "Усі опубліковані категорії; розділи 1–63, включно з 8.1/8.2 та 16.1/16.2",
        "normalization": "Прибрано колонтитули, об'єднано переноси рядків; зміст і ключ відповідей збережено.",
    }
    destination = ASSETS / "pdr.db"
    temporary = ASSETS / "pdr.db.building"
    if temporary.exists():
        temporary.unlink()
    db = sqlite3.connect(temporary)
    db.executescript("""
        PRAGMA foreign_keys=ON;
        PRAGMA user_version=1;
        CREATE TABLE topics(id INTEGER PRIMARY KEY, title TEXT NOT NULL);
        CREATE TABLE questions(id INTEGER PRIMARY KEY, topic_id INTEGER NOT NULL REFERENCES topics(id),
            number INTEGER NOT NULL, text TEXT NOT NULL, image_path TEXT, source_page INTEGER NOT NULL,
            UNIQUE(topic_id,number));
        CREATE TABLE answers(question_id INTEGER NOT NULL REFERENCES questions(id), position INTEGER NOT NULL,
            text TEXT NOT NULL, is_correct INTEGER NOT NULL CHECK(is_correct IN (0,1)),
            PRIMARY KEY(question_id,position));
        CREATE TABLE metadata(key TEXT PRIMARY KEY, value TEXT NOT NULL);
        CREATE INDEX questions_topic ON questions(topic_id,number);
        CREATE INDEX answers_correct ON answers(question_id,is_correct);
    """)
    db.executemany("INSERT INTO topics VALUES(?,?)", [(t["id"], t["section"] + ". " + t["title"]) for t in bank["topics"]])
    for q in bank["questions"]:
        correct = int(key[q["section"]][str(q["number"])] )
        assert 1 <= correct <= len(q["answers"]), (q["section"], q["number"], correct)
        db.execute("INSERT INTO questions VALUES(?,?,?,?,?,?)", (
            q["id"], q["topic_id"], q["number"], q["text"], q["image_path"], q["source_page"]))
        db.executemany("INSERT INTO answers VALUES(?,?,?,?)", [(q["id"], a["position"], a["text"],
            int(a["position"] == correct)) for a in q["answers"]])
    db.executemany("INSERT INTO metadata VALUES(?,?)", metadata.items())
    db.commit()
    db.execute("VACUUM")
    db.close()
    validate_database(temporary)
    temporary.replace(destination)
    write_json(DATA / "source_metadata.json", metadata)


def validate_database(path=ASSETS / "pdr.db"):
    from PIL import Image
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    assert db.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
    assert not db.execute("PRAGMA foreign_key_check").fetchall()
    assert db.execute("SELECT count(*) FROM topics").fetchone()[0] == EXPECTED_TOPICS
    assert db.execute("SELECT count(*) FROM questions").fetchone()[0] == EXPECTED_QUESTIONS
    assert not db.execute("SELECT question_id FROM answers GROUP BY question_id HAVING SUM(is_correct) != 1 OR count(*) NOT BETWEEN 2 AND 5").fetchall()
    key = load_key()
    titles = dict(db.execute("SELECT id,title FROM topics"))
    for qid, topic_id, number in db.execute("SELECT id,topic_id,number FROM questions"):
        section = re.match(r"^(\d+(?:\.\d+)?)\.\s", titles[topic_id])[1]
        correct = db.execute("SELECT position FROM answers WHERE question_id=? AND is_correct=1", (qid,)).fetchone()
        assert correct == (int(key[section][str(number)]),), (qid, correct)
    assets = []
    for (relative,) in db.execute("SELECT image_path FROM questions WHERE image_path IS NOT NULL"):
        assert relative.startswith("question_images/") and ".." not in relative
        image_path = ASSETS / relative
        with Image.open(image_path) as im:
            assert im.format in {"JPEG", "PNG", "WEBP"}, (relative, im.format)
            assert im.width >= 20 and im.height >= 20, relative
            im.verify()
        assets.append(relative)
    diagram_manifest = json.loads((DATA / "diagram_manifest.json").read_text(encoding="utf-8"))
    assert len(assets) == len(diagram_manifest)
    assert sum(len(d["source_images"]) for d in diagram_manifest) == EXPECTED_PDF_IMAGES
    for diagram in diagram_manifest:
        assert sha256(ASSETS / diagram["image_path"]) == diagram["sha256"], diagram["image_path"]
    report = {"status": "ok", "topics": EXPECTED_TOPICS, "questions": EXPECTED_QUESTIONS,
              "answers": db.execute("SELECT count(*) FROM answers").fetchone()[0],
              "official_keys_matched": EXPECTED_QUESTIONS, "question_images": len(assets),
              "source_images_accounted_for": EXPECTED_PDF_IMAGES, "database_sha256": sha256(path)}
    write_json(DATA / "validation_report.json", report)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    db.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--download", action="store_true", help="Download the original government PDFs")
    parser.add_argument("--prepare-only", action="store_true", help="Extract questions/images without building SQLite")
    parser.add_argument("--reuse-extracted", action="store_true", help="Use the verified data/questions.json export")
    parser.add_argument("--validate-only", action="store_true", help="Validate the shipped SQLite and image assets")
    args = parser.parse_args()
    if args.download:
        for url, path, expected_hash in [(QUESTIONS_URL, QUESTION_PDF, EXPECTED_QUESTION_SHA),
                                         (ANSWERS_URL, ANSWER_PDF, EXPECTED_ANSWER_SHA)]:
            path.parent.mkdir(parents=True, exist_ok=True)
            with urlopen(Request(url, headers={"User-Agent": "Mozilla/5.0"}), timeout=120) as response:
                content = response.read()
            assert hashlib.sha256(content).hexdigest() == expected_hash, f"Unexpected download: {path.name}"
            path.write_bytes(content)
    verify_sources()
    if args.validate_only:
        validate_database()
        return
    bank = (json.loads((DATA / "questions.json").read_text(encoding="utf-8"))
            if args.reuse_extracted else extract_bank())
    if not args.prepare_only:
        build_database(bank)


if __name__ == "__main__":
    main()
