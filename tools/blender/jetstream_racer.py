"""Build the Jetstream interceptor mesh and its menu portrait.

blender -b --factory-startup -P tools/blender/jetstream_racer.py -- /tmp/racer.png
magick /tmp/racer.png -resize 640x320 -strip -quality 94 app/src/main/assets/menu/jetstream_rally.webp
"""
import math
import os
import struct
import sys
from pathlib import Path

import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import light, link, material, ortho_camera, render, reset_scene

scene = reset_scene(640, 320)
scene.view_settings.exposure = -.85
paints = {}


def finish(name, rgb, glow=False):
    c = tuple((x / 255) ** 2.2 for x in bytes.fromhex(rgb))
    mat = material(name, c, .29, c if glow else None)
    paints[name] = (*bytes.fromhex(rgb), 255 if glow else 0)
    return mat


carbon = finish("Carbon", "202537")
dark = finish("Graphite", "0c0f1b")
titanium = finish("Titanium", "818493")
ivory = finish("Ceramic", "dce3e6")
red = finish("Racing vermilion", "f22c15")
gold = finish("Brass", "f49c2a")
glass = finish("Iridescent glass", "195880")
led = finish("Ion strip", "26efff", True)
tail = finish("Navigation", "ff411c", True)
core = finish("Turbine", "daffff", True)


def part(points, faces, mat, bevel=0):
    mesh = bpy.data.meshes.new(mat.name)
    mesh.from_pydata(points, [], faces)
    obj = link(bpy.data.objects.new(mat.name, mesh))
    mesh.materials.append(mat)
    if bevel:
        mod = obj.modifiers.new("Chamfer", "BEVEL")
        mod.width, mod.segments = bevel, 1


def plate(points, mat, h=.08, bevel=.015):
    n = len(points)
    if sum(p[0]*q[1]-p[1]*q[0] for p, q in zip(points, points[1:]+points[:1])) < 0:
        points.reverse()
    part(points+[(x, y, z-h) for x, y, z in points],
         [list(range(n)), list(reversed(range(n, n*2)))]+
         [(i, i+n, (i+1)%n+n, (i+1)%n) for i in range(n)], mat, bevel)


def tube(x, y, z, r, length, mat, taper=1, height=1, n=16):
    pts = [(x+r*k*math.cos(i*math.tau/n), y+dy, z+r*k*height*math.sin(i*math.tau/n))
           for dy, k in [(0, 1), (length, taper)] for i in range(n)]
    part(pts, [list(range(n)), list(reversed(range(n, 2*n)))]+
         [(i, i+n, (i+1)%n+n, (i+1)%n) for i in range(n)], mat)


def engine(x, y, r):
    tube(x, y+.21, 0, r, 1.45, carbon, 1.06)
    tube(x, y+1.5, 0, r*1.06, 1.9, red, .35)
    for dy, radius, length, mat in [
            (.59, 1.07, .38, red), (.88, 1.09, .05, ivory), (.47, 1.06, .1, dark),
            (.42, 1.07, .045, led), (.15, 1.04, .23, titanium), (.11, 1, .1, gold),
            (.02, .95, .12, carbon), (0, .84, .03, dark), (-.02, .73, .03, led),
            (-.04, .65, .025, glass), (-.055, .54, .025, core)]:
        tube(x, y+dy, 0, r*radius, length, mat)
    for i in range(12):
        a = i*math.pi/6
        tube(x+.92*r*math.cos(a), y+.04, .92*r*math.sin(a), .041, .36, dark, 1.5, n=5)


engine(0, -2, .57)
tube(0, -.74, .03, .84, 2.4, carbon, .7, .65, 8)
tube(0, 1.55, .04, .63, 2.3, red, .08, .72, 8)
tube(0, -.92, .4, .44, 1.15, dark, 1.32, .86, 10)
tube(0, -.62, .43, .5, 1.1, glass, 1.13, .88, 10)
tube(0, .48, .43, .565, 1.61, glass, .04, .88, 10)
for s in [-1, 1]:
    def wing(points, mat, thickness=.08, bevel=.015):
        plate([(s*x, y, z) for x, y, z in points], mat, thickness, bevel)
    engine(s*2.09, -1.33, .39)
    wing([(.34, 2.6, .1), (2.95, -1.22, .04), (2.89, -1.62, .04), (.38, -1.26, .1)], carbon, .26)
    wing([(.48, 1.96, .25), (2.05, .02, .17), (1.84, -1.17, .17), (.36, -.91, .25)], red, .13)
    wing([(.42, 1.74, .28), (1.72, .29, .21), (1.59, -.48, .22), (.66, .34, .28)], ivory)
    wing([(.35, 2.47, .36), (.79, 1.47, .54), (.76, -1.02, .54), (.48, -1.51, .38)], red, .26)
    wing([(.63, .88, .57), (.78, .67, .57), (.76, -.91, .57), (.62, -.67, .57)], gold)
    wing([(.58, -1.1, .09), (1.88, -1.22, .06), (1.83, -1.47, .06), (.65, -1.44, .09)], dark, .22)
    tube(1.24*s, -1.5, .01, .55, .06, tail, height=.065, n=8)
    tube(2.09*s, -.23, .22, .23, 2.61, ivory, .09, .83, 8)
    tube(2.09*s, -.31, .33, .105, 1.52, carbon, .15, 1, 8)
    wing([(2.36, .38, .13), (2.96, -1.51, .04), (2.58, -1.5, .08)], ivory)
    wing([(2.38, -.14, .15), (2.88, -1.28, .96), (2.94, -1.62, 1.04), (2.55, -1.58, .12)], red, .12)
    wing([(2.72, -.88, .75), (2.88, -1.28, 1), (2.95, -1.64, 1.08), (2.85, -1.57, .82)], led)
    for i in range(5):
        x = .92 + i*.15
        wing([(x, -.38, .31), (x+.115, -.52, .31), (x+.1, -.98, .31), (x, -.94, .31)], carbon)
    tube(s*.49, -1.73, .34, .058, .7, titanium, n=7)
    tube(s*.49, -1.75, .34, .04, .04, led, n=7)

# Interleaved GLES vertices in chase coordinates, with signed normals and an emissive channel.
path = Path(__file__).resolve().parents[2]/"app/src/main/assets/jetstream/interceptor.mesh"
deps = bpy.context.evaluated_depsgraph_get()
with path.open("wb") as f:
    for obj in scene.objects:
        mesh = obj.evaluated_get(deps).to_mesh()
        color = paints[mesh.materials[0].name]
        for tri in mesh.loop_triangles:
            a, b, c = tri.normal
            for i in tri.vertices:
                x, y, z = mesh.vertices[i].co
                f.write(struct.pack("<3f4b4B", x, z, y, round(a*127), round(c*127), round(b*127), 0, *color))

ortho_camera(scene, 6.6, (0, .13, .08), tilt=24)
light("Key", "AREA", (-3, -4, 6), (25, -20, 0), 790, (1, .86, .72), 5)
light("Rim", "AREA", (0, 4, 4), (-45, 0, 0), 1100, (.42, .85, 1), 4)
light("Fill", "AREA", (4, -4, 2), (48, 29, 0), 470, (.4, .6, 1), 3)
render(scene, sys.argv[-1])
