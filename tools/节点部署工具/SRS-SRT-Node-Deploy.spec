# -*- mode: python ; coding: utf-8 -*-


a = Analysis(
    ['srs_deploy_gui.py'],
    pathex=[],
    binaries=[],
    datas=[('srs-node-deploy.ico', '.'), ('srs-node-install.sh', '.'), ('srt-node-install.sh', '.'), ('todesk-node-install.sh', '.')],
    hiddenimports=['paramiko'],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
    optimize=0,
)
pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.datas,
    [],
    name='SRS-SRT-Node-Deploy',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    upx_exclude=[],
    runtime_tmpdir=None,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=['srs-node-deploy.ico'],
)
