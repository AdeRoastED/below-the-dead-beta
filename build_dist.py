#!/usr/bin/env python3
"""Below the Dead - distribution builder (Adeba Studio).

ONE authoritative source (index.html + sw.js + assets in the project root) -> two builds:

  dist/player/  normal player build: BUILD='player'. Every block between the QA markers is
                physically deleted (QA panel, test mode, unlock-all switch, store-shot tools,
                simulated ads and simulated purchases). Saves: btd_*  caches: btd-*
  dist/qa/      private QA build: BUILD='qa'. Everything kept. Saves: btdqa_*  caches: btdqa-*
                (QA progress never touches player progress, even on the same phone/website).

Markers in the source:
  JavaScript : /*<QA>*/ ... /*</QA>*/
  HTML       : <!--<QA>--> ... <!--</QA>-->
  Google Fonts block (replaced by local fonts when fonts/ is present):
               <!--<GFONTS>--> ... <!--</GFONTS>-->

Usage:  python3 tools/build_dist.py            (from the project root)
        python3 tools/build_dist.py --out DIR
No third-party packages are needed. Nothing is uploaded anywhere.
"""
import hashlib, json, os, re, shutil, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'dist')
if '--out' in sys.argv:
    OUT = os.path.abspath(sys.argv[sys.argv.index('--out') + 1])

COPY_FILES = ['manifest.json', 'icon-180.png', 'icon-192.png', 'icon-512.png', 'icon-512-maskable.png', 'LICENSE']
COPY_DIRS = ['sprites']          # fonts/ is added when present
FONT_FILES = ['fonts.css']       # fonts/fonts.css + the font files it lists + licence files


def die(msg):
    print('BUILD FAILED: ' + msg)
    sys.exit(1)


def strip_blocks(text, open_m, close_m):
    out, i, n = [], 0, 0
    while True:
        a = text.find(open_m, i)
        if a < 0:
            out.append(text[i:])
            break
        b = text.find(close_m, a)
        if b < 0:
            die('unclosed marker ' + open_m)
        out.append(text[i:a])
        i = b + len(close_m)
        n += 1
    return ''.join(out), n


def build(kind):
    dst = os.path.join(OUT, kind)
    if os.path.exists(dst):
        shutil.rmtree(dst)
    os.makedirs(dst)
    html = open(os.path.join(ROOT, 'index.html'), encoding='utf-8').read()
    sw = open(os.path.join(ROOT, 'sw.js'), encoding='utf-8').read()
    if html.count("const BUILD = 'dev';") != 1:
        die("index.html must contain exactly one: const BUILD = 'dev';")
    html = html.replace("const BUILD = 'dev';", "const BUILD = '%s';" % kind)
    removed = 0
    if kind == 'player':
        html, a = strip_blocks(html, '/*<QA>*/', '/*</QA>*/')
        html, b = strip_blocks(html, '<!--<QA>-->', '<!--</QA>-->')
        removed = a + b
        for bad in ['/*<QA>*/', '/*</QA>*/', '<!--<QA>-->', '<!--</QA>-->', 'id="testRow"', 'id="qaPanel"', 'id="adScreen"', 'id="buyScreen"', 'id="pauseCrowd"', 'id="pauseCk"']:
            if bad in html:
                die('player build still contains ' + bad)
    else:
        html = html.replace('<!--<QA>-->', '').replace('<!--</QA>-->', '').replace('/*<QA>*/', '').replace('/*</QA>*/', '')
        sw = sw.replace("const PFX = 'btd-';", "const PFX = 'btdqa-';")
        if "const PFX = 'btdqa-';" not in sw:
            die('could not set the QA cache prefix in sw.js')
    # fonts: local when fonts/fonts.css exists, otherwise Google Fonts stays (documented limitation)
    fonts_dir = os.path.join(ROOT, 'fonts')
    local_fonts = os.path.exists(os.path.join(fonts_dir, 'fonts.css'))
    if local_fonts:
        html, _ = re.subn(r'<!--<GFONTS>-->.*?<!--</GFONTS>-->', '<link rel="stylesheet" href="fonts/fonts.css">', html, flags=re.S)
        shutil.copytree(fonts_dir, os.path.join(dst, 'fonts'))
        sw = sw.replace("const CORE = ['./',", "const CORE = ['./', './fonts/fonts.css'," + ','.join("'./fonts/%s'" % f for f in sorted(os.listdir(fonts_dir)) if f.endswith(('.woff2', '.woff', '.ttf'))) + ",", 1)
    else:
        html = html.replace('<!--<GFONTS>-->', '').replace('<!--</GFONTS>-->', '')
    open(os.path.join(dst, 'index.html'), 'w', encoding='utf-8').write(html)
    open(os.path.join(dst, 'sw.js'), 'w', encoding='utf-8').write(sw)
    for f in COPY_FILES:
        p = os.path.join(ROOT, f)
        if not os.path.exists(p):
            die('missing ' + f)
        shutil.copy2(p, dst)
    for d in COPY_DIRS:
        shutil.copytree(os.path.join(ROOT, d), os.path.join(dst, d))
    if kind == 'qa':
        m = json.load(open(os.path.join(dst, 'manifest.json'), encoding='utf-8'))
        m['name'] = 'Below the Dead QA'
        m['short_name'] = 'BtD QA'
        m['id'] = './?qa=1'
        m['start_url'] = './?app=1&qa=1'
        json.dump(m, open(os.path.join(dst, 'manifest.json'), 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
    # every asset the service worker lists must exist
    missing = []
    for u in re.findall(r"'\./([^'?]+)(?:\?v=\d+)?'", sw):
        if u and not os.path.exists(os.path.join(dst, u)):
            missing.append(u)
    if missing:
        die('%s build: service worker lists missing files: %s' % (kind, missing[:10]))
    # checksums for the package
    sums = []
    for root, _, files in os.walk(dst):
        for f in sorted(files):
            p = os.path.join(root, f)
            sums.append('%s  %s' % (hashlib.sha256(open(p, 'rb').read()).hexdigest(), os.path.relpath(p, dst)))
    open(os.path.join(dst, 'SHA256SUMS.txt'), 'w').write('\n'.join(sorted(sums, key=lambda x: x[66:])) + '\n')
    size = sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(dst) for f in fs)
    print('%-6s -> %s  (%d files, %.1f MB, QA blocks removed: %d, fonts: %s)' % (kind, dst, len(sums) + 1, size / 1e6, removed, 'local' if local_fonts else 'Google Fonts (online)'))


if __name__ == '__main__':
    build('player')
    build('qa')
