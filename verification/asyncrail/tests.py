#!/usr/bin/env python3
# SPDX-License-Identifier: LGPL-3.0-only
# Copyright (c) 2026 RTMU Optimization contributors.
"""Offline tests. Use the integrated NeoForge JAR."""
from pathlib import Path
import tempfile
import zipfile
import shutil
import subprocess
import os
import argparse

root=Path(__file__).resolve().parent
tests=root/'tests'
ap=argparse.ArgumentParser()
ap.add_argument('--jdk',type=Path,required=True)
ap.add_argument('--rtmu',type=Path,required=True)
ap.add_argument('--libraries',type=Path,required=True)
ap.add_argument('--neo',default='21.1.267')
ap.add_argument('--egl',action='store_true',help='Additional Linux Mesa/EGL software tests')
ap.add_argument("--pack",type=Path,action="append",default=[])
args=ap.parse_args()
lib=args.libraries.resolve()
binary=args.rtmu.resolve()
if not binary.is_file():ap.error('Specify a built RTMU jar')
jdk=args.jdk.resolve()
base=[binary]
for family in ['org/ow2/asm/asm*','it/unimi/dsi/fastutil','org/apache/logging/log4j/log4j-*','org/slf4j/slf4j-api','com/mojang/*','com/google/guava/guava','com/google/code/gson/gson']:
    for group in lib.glob(family):
        if group.name=='minecraft':continue
        jars=list(group.glob('*/*.jar'))
        if jars:
            import re
            base.append(max(jars,key=lambda x:tuple(map(int,re.findall(r'\d+',x.parent.name)))))

for path in ['**/sponge-mixin-0.16*.jar','com/google/guava/guava/32.1.2-jre/*.jar',
             'com/google/code/gson/gson/2.10.1/*.jar','net/neoforged/neoforge/'+args.neo+'/**/*.jar',
             'net/minecraft/client/1.21.1-*/**/*srg.jar','net/minecraft/client/1.21.1-*/**/*extra.jar','org/lwjgl/*/3.3.3/*.jar','**/*.jar']:
    base.extend(sorted(lib.glob(path)))
base=list(dict.fromkeys(base))

def invoke(program,flags,env=None):
    # A response file keeps the Prism classpath out of the shell.
    def quote(v):
        return '"'+str(v).replace('\\','/').replace('"','\\"')+'"'
    argfile=tmp/'launch.args'
    argfile.write_text('\n'.join(map(quote,flags)),encoding='utf8')
    exe=program+('.exe' if os.name=='nt' else '')
    subprocess.run([str(jdk/'bin'/exe),'@'+str(argfile)],cwd=tmp,check=True,env=env)

def cp(*dirs):return os.pathsep.join(map(str,[*dirs,*base]))
def compile_to(dest,classpath,files):
    invoke('javac',['--release','21','-proc:none','-cp',classpath,'-d',dest,*files])

with tempfile.TemporaryDirectory() as d:
    tmp=Path(d)
    stage=tmp/'alpha6'
    qa=stage/'qa'
    sim=stage/'sim'
    sim.mkdir(parents=True)
    shutil.copytree(tests/'META-INF',qa/'META-INF')
    shutil.copyfile(tests/'fixture.mqo',stage/'qa-rail.mqo')
    with zipfile.ZipFile(stage/'qa-rail.mqoz','w',8) as z:z.write(stage/'qa-rail.mqo','test.mqo')
    compile_to(qa,cp(),[tests/'Service.java',tests/'Properties.java'])
    invoke('java',['-cp',cp(qa),'qa.Service'])
    classes=cp(sim,stage/'transformed')
    compile_to(sim,classes,[tests/(name+'.java') for name in
        ['Test','Verify','Checks','RenderType','LegacyRenderTypes','RtmuRenderTypes']])
    options=['-Dasyncrail.'+k+'=true' for k in ['indexed','instances','regions','periodic','skipEmpty','prefetch']]
    for name,flags in [('Test',[]),('Verify',[]),('Verify',options),('Checks',options)]:
        invoke('java',['-Xverify:all',*flags,'-cp',classes,'asyncrail.'+name])
    if args.pack:
        package="com.portofino.realtrainmodunofficial.script"
        test="LegacyPackGeometryRegression"
        compile_to(sim,classes,[root.parents[1]/"src/test/java"/package.replace(".","/")/(test+".java")])
        for pack in args.pack:
            invoke("java",["-Xverify:all","-cp",classes,package+"."+test,pack.resolve()])
    if args.egl:
        env=dict(os.environ,EGL_PLATFORM='surfaceless',LIBGL_ALWAYS_SOFTWARE='true')
        subprocess.run(['gcc','-fPIC','-shared','-I'+str(jdk/'include'),'-I'+str(jdk/'include/linux'),
                       tests/'egl.c','-lEGL','-o',sim/'egl.so'],check=True)
        compile_to(sim,classes,[tests/'Graphics.java'])
        invoke('java',['-Xverify:all','-Dasyncrail.uploadMicros=1','-cp',classes,'asyncrail.Graphics'],env)
        invoke('java',['-Xverify:all','-Dasyncrail.uploadMicros=1','-Dasyncrail.pbo=true','-cp',classes,'asyncrail.Graphics'],env)
        invoke('java',['-Xverify:all','-cp',classes,'asyncrail.Graphics','large'],env)
        invoke('java',['-Xverify:all','-Dasyncrail.uploadMicros=1','-Dasyncrail.disableUploadFence=true','-cp',classes,'asyncrail.Graphics','pool'],env)
        invoke('java',['-Xverify:all','-Dasyncrail.uploadMicros=1','-Dasyncrail.disableVboPool=true','-Dasyncrail.disableTexturePool=true','-cp',classes,'asyncrail.Graphics'],env)
        gl=stage/'gltest'
        gl.mkdir()
        compile_to(gl,classes,[tests/'Vanilla.java',*(tests/'gltest').glob('*.java')])
        invoke('java',['-Xverify:all','-Dasyncrail.instances=true','-Dasyncrail.regions=true',
                       '-cp',cp(gl,sim,stage/'transformed'),'asyncrail.Vanilla'],env)
print('All requested checks passed.')
