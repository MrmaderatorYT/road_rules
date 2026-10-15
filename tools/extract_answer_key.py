#!/usr/bin/env python3
"""Reproduce the verified official 2025 Ukrainian theory-exam answer key.

The compact answer strings are a complete transcription of the 11-page table,
visually checked cell by cell after OCR. Their SHA-256 binding prevents applying
this transcription to another edition. Section labels and every question number
must exactly match the separately extracted question manifest. No answers are
inferred from question wording or filled with defaults.

Default mode uses only the Python standard library. Optional --ocr-audit retains
source-cell images and raw OCR diagnostics for independent inspection; it needs
NumPy, Pillow, pypdf, ImageMagick and Tesseract. OCR alone is intentionally not an
authority for these scanned digits. The last-page corroboration and six corrected
OCR readings are documented in data/answer_key_verification.json.
"""
from pathlib import Path
import argparse
import csv
import hashlib
import json
import subprocess
import tempfile

SOURCE_SHA256 = "40d2db5467af027c3e806db51bba9517be2e8487a8ad2d22a2bebf8c3830ccc6"

# One character per answer, in question-number order, starting with question 1.
VERIFIED_ANSWERS = {
    '1': '3141132211312121122221333112253112333212213143143231211211111112121222212223132',
    '2': '2342432453433123513414525434325535223',
    '3': '2232131241212232',
    '4': '13152252342221125323512211',
    '5': '1432212225223322',
    '6': '1332132222431242132232',
    '7': '22233225',
    '8.1': '221331313322143333442114132131243531222411223333112313422222321222123554432533324122',
    '8.2': '1122151',
    '9': '433314312313434513233333322333324532321232122142333324223531',
    '10': '4121211231331242212211322143241443314254331322255354323433343122212323112223',
    '11': '312222222333331212354523511212453515225',
    '12': '32433333222431221151251224143112222122222',
    '13': '3222233453531',
    '14': '13323332432111222212212231212121232125242251112222223311',
    '15': '4231444312211312244231344422123222222222132142522512225141525312533454113312352514511553522122112',
    '16.1': '2312222122322123313113322223415111',
    '16.2': '1122111212112231332222222222332332222111244423332234112212122221223212122143221322232323252233223222513213212',
    '17': '42214112113',
    '18': '3332323313233324212',
    '19': '223433311122313224332213232222121',
    '20': '2312541223412322223514134342222',
    '21': '325143231121',
    '22': '333355',
    '23': '24243424443333351132',
    '24': '21233135142232',
    '25': '42335313',
    '26': '2343311412121',
    '27': '4254335232213',
    '28': '11213141',
    '29': '3',
    '30': '13432221121333',
    '31': '432334343323123242',
    '32': '23212',
    '33': '322321344314332554435435242133554213331324445224342133234231525312233243322321332422235312331431422322114142411344451312323242222215321143133542131142213434211223213221223311112125423334234235141222513333221423353322122351243314213122422233323523241231531223123543422432421253243243121323234351332111321221222333152511443112521212535313211211312112121111213',
    '34': '33324313231211133321222213333222412',
    '35': '222224232233333423112233113123323321112115122211212231112241112331123313211123333141212111212213111312323211211341122223343323322333323111321134131214121122313123111211114',
    '36': '33121131',
    '37': '131223123121123313111232222212131112112121142131411131341134',
    '38': '32331442322114',
    '39': '222242',
    '40': '3323411134123321333332122231231',
    '41': '4211131433332',
    '42': '52333331111341215254',
    '43': '1135555232344443351213233331533143',
    '44': '2214235133335513',
    '45': '211342341111241111311112112112343',
    '46': '323154315',
    '47': '4343332',
    '48': '2123223111113425313223344113533543313332232532234122222132134121221231315331134141331321',
    '49': '3211333133431441121134212132333251312331124221314232313',
    '50': '223344222421',
    '51': '1421331223143223131211212134431352233325224',
    '52': '353324352134312121121321422222311224222412522313135452123133212222',
    '53': '231334312333112131441422131351333341314232313',
    '54': '422132333433313321214321231413243324',
    '55': '323233413333323133344332232432',
    '56': '251333222232221312233',
    '57': '31332',
    '58': '332',
    '59': '211124131133211',
    '60': '234241113413311444',
    '61': '1112333',
    '62': '1133442231144111',
    '63': '344332133332',
}

VERIFICATION = {'source_file': 'data/sources/answers_2025_225.pdf',
 'source_sha256': '40d2db5467af027c3e806db51bba9517be2e8487a8ad2d22a2bebf8c3830ccc6',
 'source_order': {'number': '225', 'date': '2025-10-29'},
 'questions': 2332,
 'sections': 65,
 'coverage': 'Exact section and question-number equality with data/question_manifest.json; no missing or '
             'extra answers.',
 'method': 'Table grid detection and two OCR passes; every current-source answer cell visually checked '
           'against labeled verification sheets. Faint final-page values independently transcribed and '
           'corroborated with the earlier official vector key.',
 'visual_review': {'pages_1_through_5': 'All source digits and candidate values reviewed; four corrections '
                                        'applied.',
                   'pages_6_through_10': 'All source digits and candidate values independently reviewed; two '
                                         'corrections applied.',
                   'page_11': 'All 177 answers independently transcribed from the current scan; all matched '
                              'the earlier official key.'},
 'corrected_ocr_entries': [{'section': '1',
                            'question': 39,
                            'ocr_candidate': None,
                            'verified_answer': 1,
                            'verification': 'Visually read from the corresponding cell of the current '
                                            'official scanned answer table.'},
                           {'section': '14',
                            'question': 47,
                            'ocr_candidate': None,
                            'verified_answer': 2,
                            'verification': 'Visually read from the corresponding cell of the current '
                                            'official scanned answer table.'},
                           {'section': '19',
                            'question': 26,
                            'ocr_candidate': 5,
                            'verified_answer': 3,
                            'verification': 'Visually read from the corresponding cell of the current '
                                            'official scanned answer table.'},
                           {'section': '20',
                            'question': 6,
                            'ocr_candidate': 1,
                            'verified_answer': 4,
                            'verification': 'Visually read from the corresponding cell of the current '
                                            'official scanned answer table.'},
                           {'section': '33',
                            'question': 293,
                            'ocr_candidate': 2,
                            'verified_answer': 5,
                            'verification': 'Visually read from the corresponding cell of the current '
                                            'official scanned answer table.'},
                           {'section': '33',
                            'question': 333,
                            'ocr_candidate': 3,
                            'verified_answer': 5,
                            'verification': 'Visually read from the corresponding cell of the current '
                                            'official scanned answer table.'}],
 'faint_cell_corroboration': [{'section': '53',
                               'question': 39,
                               'verified_answer': 4,
                               'reason': 'Current scan loses the left stroke of the printed 4; earlier '
                                         'official vector key and current question options independently '
                                         'confirm 4.'},
                              {'section': '62',
                               'question': 6,
                               'verified_answer': 4,
                               'reason': 'Current scan loses the left stroke of the printed 4; earlier '
                                         'official vector key and current question options independently '
                                         'confirm 4.'}],
 'supplemental_reference_url': 'https://hsc.gov.ua/wp-content/uploads/2021/12/Numeratsiya-vidpovidej-na-pitannya-u-formati-HL-3.pdf',
 'supplemental_reference_usage': 'Corroboration only; older sections differ from the current bank and were '
                                 'not substituted wholesale.',
 'supplemental_transcripts': ['data/sources/answers_legacy_reference_web_start.txt',
                              'data/sources/answers_legacy_reference_web.txt']}


def group_positions(values):
    groups = []
    for v in values:
        if groups and v - groups[-1][-1] <= 2:
            groups[-1].append(int(v))
        else:
            groups.append([int(v)])
    return [sum(g) / len(g) for g in groups]


def extract_cells(pdf, work):
    import numpy as np
    from PIL import Image, ImageOps
    from pypdf import PdfReader

    records=[]
    for page_no,page in enumerate(PdfReader(pdf).pages,1):
        native=work/f'key-native-{page_no:02}.png'
        deskew=work/f'key-deskew-{page_no:02}.png'
        if not native.exists(): page.images[0].image.save(native)
        if not deskew.exists(): subprocess.run(['magick',str(native),'-deskew','40%',str(deskew)],check=True)
        im=Image.open(deskew).convert('L');a=np.array(im);b=a<(190 if page_no==11 else 150)
        ymin,ymax=(400,1700) if page_no==1 else (40,1460 if page_no==11 else 1700)
        ys=group_positions([y for y in np.where(b[:,260:800].mean(1)>(.25 if page_no==11 else .4))[0] if ymin<y<ymax])
        if page_no==11:
            fixed=[]
            for y in ys:
                if fixed:
                    prev=fixed[-1];gap=y-prev
                    if gap>40:
                        n=round(gap/27)
                        fixed.extend(prev+gap*k/n for k in range(1,n))
                fixed.append(y)
            ys=fixed
        # Fit full-height vertical rules so a printed '1' cannot masquerade
        # as a cell boundary. Scanned pages retain small perspective skew.
        y0=ys[0]; yy=np.arange(round(ys[0])+5,round(ys[-1])-3)
        xx=np.arange(230,850); candidates=[]
        for slope in np.arange(-.02,.021,.0005):
            cols=np.round(xx[None,:]+(yy[:,None]-y0)*slope).astype(int)
            weights=(a[yy[:,None],cols]<190).mean(0)
            fitted=[];score=0
            for expected in [250+70*i for i in range(9)]:
                select=(xx>=expected-15)&(xx<=expected+20)
                idx=np.argmax(weights[select]);score+=float(weights[select][idx])
                fitted.append(int(xx[select][idx]))
            candidates.append((score,float(slope),fitted))
        _,slope,bases=max(candidates)
        atlas=Image.new('L',(8*240,len(ys)*140),255)
        for row,(top,bottom) in enumerate(zip(ys,ys[1:])):
            xs=[round(x+((top+bottom)/2-y0)*slope) for x in bases]
            for col,(left,right) in enumerate(zip(xs,xs[1:])):
                box=(left+3,round(top)+3,right-3,round(bottom)-3)
                crop=im.crop(box)
                # Contrast is poor on the last scanned page; retain grayscale.
                crop=ImageOps.autocontrast(crop,cutoff=1) if page_no==11 else crop
                ink=np.array(im.crop(box))<190
                nonempty=int(ink.sum())>5
                resized=crop.resize((crop.width*3,crop.height*3),Image.Resampling.LANCZOS)
                # All table figures are aligned to the right of each cell.
                if nonempty: atlas.paste(resized,(col*240+(240-resized.width)//2,row*140+(140-resized.height)//2))
                records.append(dict(page=page_no,row=row,col=col,box=box,nonempty=nonempty))
        atlas_path=work/f'atlas-{page_no:02}.png';atlas.save(atlas_path)
        out=work/f'atlas-{page_no:02}'
        if not out.with_suffix('.tsv').exists():
            subprocess.run(['tesseract',str(atlas_path),str(out),'--psm','6','-c','tessedit_char_whitelist=0123456789 ','tsv'],check=True,capture_output=True)
        tokens={}
        for t in csv.DictReader(out.with_suffix('.tsv').open(),delimiter='\t'):
            if t['text'].strip():
                col=int((int(t['left'])+int(t['width'])/2)//240)
                row=int((int(t['top'])+int(t['height'])/2)//140)
                tokens.setdefault((row,col),[]).append((t['text'],float(t['conf'])))
        for r in records:
            if r['page']==page_no:
                hits=tokens.get((r['row'],r['col']),[])
                r['text']=''.join(t[0] for t in hits)
                r['confidence']=min((t[1] for t in hits),default=-1)
        print('page',page_no,'rows',len(ys)-1,'ocr tokens',len(tokens),flush=True)
    return records


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pdf", default="data/sources/answers_2025_225.pdf")
    parser.add_argument("--manifest", default="data/question_manifest.json")
    parser.add_argument("--output", default="data/answer_key.json")
    parser.add_argument("--verification-output", default="data/answer_key_verification.json")
    parser.add_argument("--work", help="Optional directory for OCR audit images; defaults to a temporary directory")
    parser.add_argument("--ocr-audit", action="store_true", help="Also render table cells and run raw OCR diagnostics")
    args = parser.parse_args()

    source = Path(args.pdf)
    actual_hash = hashlib.sha256(source.read_bytes()).hexdigest()
    if actual_hash != SOURCE_SHA256:
        parser.error("Source PDF differs from the visually verified edition. Review its answer table before importing.")
    manifest = json.loads(Path(args.manifest).read_text(encoding="utf-8"))
    key = {
        section: {str(number): int(answer) for number, answer in enumerate(answers, 1)}
        for section, answers in VERIFIED_ANSWERS.items()
    }
    expected_sections = {topic["section"] for topic in manifest["topics"]}
    if set(key) != expected_sections:
        parser.error("The question manifest sections do not match the verified answer table.")
    for topic in manifest["topics"]:
        section = topic["section"]
        expected = {str(number) for number in topic["question_numbers"]}
        if set(key[section]) != expected:
            parser.error(f"Question-number coverage mismatch in section {section}.")
        if not all(1 <= value <= 5 for value in key[section].values()):
            parser.error(f"Invalid choice number in section {section}.")
    count = sum(len(answers) for answers in key.values())
    if count != 2332 or len(key) != 65:
        parser.error("Unexpected official bank coverage.")

    if args.ocr_audit:
        work = Path(args.work or tempfile.mkdtemp(prefix="pdr-answer-key-")).resolve()
        work.mkdir(parents=True, exist_ok=True)
        records = extract_cells(source, work)
        (work / "cells.json").write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
        print(f"Raw OCR diagnostics: {work / 'cells.json'}")

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(key, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    audit = Path(args.verification_output)
    audit.parent.mkdir(parents=True, exist_ok=True)
    audit.write_text(json.dumps(VERIFICATION, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Verified {count} answers across {len(key)} sections; exact manifest coverage; source SHA-256 matched.")


if __name__ == "__main__":
    main()
