"""Builds the installable web app (site/) from the app page and the files in pwa/.
Used by the GitHub workflow and for local checks:  python3 tools/make_site.py"""
import os, re, shutil, json

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
name = re.search(r'versionName "([^"]+)"', open(os.path.join(root, 'app/build.gradle')).read()).group(1)
out = os.path.join(root, 'site')
shutil.rmtree(out, ignore_errors=True)
shutil.copytree(os.path.join(root, 'pwa'), out)

page = open(os.path.join(root, 'app/src/main/assets/index.html'), encoding='utf-8').read()
tags = ('<link rel="manifest" href="manifest.webmanifest">'
        '<link rel="apple-touch-icon" href="icon-180.png">'
        '<link rel="icon" type="image/png" href="icon-192.png">'
        '<meta name="apple-mobile-web-app-capable" content="yes">'
        '<meta name="mobile-web-app-capable" content="yes">'
        '<meta name="apple-mobile-web-app-title" content="BasketZ">'
        '<meta name="apple-mobile-web-app-status-bar-style" content="default">'
        '<meta name="theme-color" content="#F0F3F1">')
anchor = 'viewport-fit=cover">'
assert anchor in page
page = page.replace(anchor, anchor + tags, 1)
open(os.path.join(out, 'index.html'), 'w', encoding='utf-8').write(page)

sw = open(os.path.join(out, 'sw.js')).read().replace('__VERSION__', name)
open(os.path.join(out, 'sw.js'), 'w').write(sw)
json.dump({'name': name}, open(os.path.join(out, 'version.json'), 'w'))
open(os.path.join(out, '.nojekyll'), 'w').close()
print('site built for version', name)
