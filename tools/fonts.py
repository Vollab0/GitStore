# Fonts of the app, from Google Sans Flex (SIL Open Font License). Usage: fonts.py google-sans-flex-latin-full-normal.woff2
import pathlib,sys
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools import subset
R=pathlib.Path(__file__).resolve().parent.parent/'res/font'
for name,wght in (('bold',700),('text',450)):
    f=TTFont(sys.argv[1]);f.flavor=None
    f=instancer.instantiateVariableFont(f,{a.axisTag:{'wght':wght,'wdth':100,'opsz':24}.get(a.axisTag,a.defaultValue) for a in f['fvar'].axes})
    o=subset.Options();o.layout_features=['kern'];s=subset.Subsetter(o);s.populate(unicodes=list(range(32,384))+[0x2013,0x2019,0x2026,0xb7,0x152,0x153]);s.subset(f);f.save(R/f'{name}.ttf')
    print(name,[c for c in 'éèàœÉ’–…· ' if ord(c) not in f.getBestCmap()])
