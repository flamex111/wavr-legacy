"""Generate wavr icon.ico/icon.png/tray icons from the in-repo wavr icon.
Binaries can't go through snapshot push, so CI regenerates them."""
from PIL import Image
import os
src = "desktop/src/main/resources/icons/1-wavrmark.png"  # wavr "w" mark, NOT BitChord red logo
out = "desktop-electron/desktop/build"
os.makedirs(out, exist_ok=True)
im = Image.open(src).convert("RGBA").resize((512,512), Image.LANCZOS)
im.save(f"{out}/icon.png")
im.save(f"{out}/icon.ico", sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
for name,size in [("tray.png",16),("tray@2x.png",32),("tray@3x.png",48)]:
    im.resize((size,size), Image.LANCZOS).save(f"{out}/{name}")
print("icon.ico generated", os.path.getsize(f"{out}/icon.ico"))
