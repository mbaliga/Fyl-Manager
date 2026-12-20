/**
 * Tiny ISO 10303-21 (STEP AP214) writer used for the test fixture: an assembly of boxes and cylinders
 * (millimetres) as advanced B-reps with colours. `generateStep()` is deterministic.
 */
type V3 = [number, number, number];
const sub = (a: V3, b: V3): V3 => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
const cross = (a: V3, b: V3): V3 => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const len = (a: V3) => Math.hypot(a[0], a[1], a[2]);
const unit = (a: V3): V3 => { const l = len(a) || 1; return [a[0] / l, a[1] / l, a[2] / l]; };
const f = (n: number) => { const s = (Math.round(n * 1e6) / 1e6).toString(); return /[.eE]/.test(s) ? s : s + "."; };
const t3 = (v: V3) => `(${v.map(f).join(",")})`;

export type PartSpec =
  | { kind: "box"; name: string; origin: V3; size: V3; color?: [number, number, number] }
  | { kind: "cylinder"; name: string; origin: V3; radius: number; height: number; color?: [number, number, number] };

export function generateStep(assemblyName: string, parts: PartSpec[], fileName = "assembly.step"): string {
  const lines: string[] = [];
  let n = 0;
  const add = (body: string) => { lines.push(`#${++n}=${body};`); return `#${n}`; };
  const pt = (v: V3) => add(`CARTESIAN_POINT('',${t3(v)})`);
  const dir = (v: V3) => add(`DIRECTION('',${t3(unit(v))})`);
  const ax = (o: V3, z: V3, x: V3) => add(`AXIS2_PLACEMENT_3D('',${pt(o)},${dir(z)},${dir(x)})`);

  // ---- context
  const appCtx = add(`APPLICATION_CONTEXT('core data for automotive mechanical design processes')`);
  add(`APPLICATION_PROTOCOL_DEFINITION('international standard','automotive_design',2000,${appCtx})`);
  const prodCtx = add(`PRODUCT_CONTEXT('',${appCtx},'mechanical')`);
  const pdCtx = add(`PRODUCT_DEFINITION_CONTEXT('part definition',${appCtx},'design')`);
  const mm = add(`(LENGTH_UNIT()NAMED_UNIT(*)SI_UNIT(.MILLI.,.METRE.))`);
  const rad = add(`(NAMED_UNIT(*)PLANE_ANGLE_UNIT()SI_UNIT($,.RADIAN.))`);
  const sr = add(`(NAMED_UNIT(*)SI_UNIT($,.STERADIAN.)SOLID_ANGLE_UNIT())`);
  const unc = add(`UNCERTAINTY_MEASURE_WITH_UNIT(LENGTH_MEASURE(1.E-05),${mm},'distance_accuracy_value','')`);
  const gctx = add(`(GEOMETRIC_REPRESENTATION_CONTEXT(3)GLOBAL_UNCERTAINTY_ASSIGNED_CONTEXT((${unc}))GLOBAL_UNIT_ASSIGNED_CONTEXT((${mm},${rad},${sr}))REPRESENTATION_CONTEXT('',''))`);

  const product = (name: string) => {
    const p = add(`PRODUCT('${name}','${name}','',(${prodCtx}))`);
    add(`PRODUCT_RELATED_PRODUCT_CATEGORY('part','',(${p}))`);
    const pdf = add(`PRODUCT_DEFINITION_FORMATION('','',${p})`);
    const pd = add(`PRODUCT_DEFINITION('design','',${pdf},${pdCtx})`);
    const pds = add(`PRODUCT_DEFINITION_SHAPE('','',${pd})`);
    return { pd, pds };
  };
  const colourFor = (solid: string, rgb: [number, number, number]) => {
    const c = add(`COLOUR_RGB('',${f(rgb[0])},${f(rgb[1])},${f(rgb[2])})`);
    const fill = add(`FILL_AREA_STYLE_COLOUR('',${c})`);
    const fas = add(`FILL_AREA_STYLE('',(${fill}))`);
    const sfa = add(`SURFACE_STYLE_FILL_AREA(${fas})`);
    const side = add(`SURFACE_SIDE_STYLE('',(${sfa}))`);
    const usage = add(`SURFACE_STYLE_USAGE(.BOTH.,${side})`);
    const psa = add(`PRESENTATION_STYLE_ASSIGNMENT((${usage}))`);
    add(`STYLED_ITEM('',(${psa}),${solid})`);
  };

  // ---- geometry builders: return the MANIFOLD_SOLID_BREP id
  const lineEdge = (a: { v: string; p: V3 }, b: { v: string; p: V3 }) => {
    const d = sub(b.p, a.p);
    const line = add(`LINE('',${pt(a.p)},${add(`VECTOR('',${dir(d)},${f(len(d))})`)})`);
    return add(`EDGE_CURVE('',${a.v},${b.v},${line},.T.)`);
  };
  const face = (loop: string, surface: string, same: boolean, bound = true) =>
    add(`ADVANCED_FACE('',(${add(`FACE_OUTER_BOUND('',${loop},.T.)`)}),${surface},${same ? ".T." : ".F."})`) + (bound ? "" : "");

  const box = (o: V3, s: V3) => {
    const P: V3[] = [];
    for (const z of [0, 1]) for (const [x, y] of [[0, 0], [1, 0], [1, 1], [0, 1]]) P.push([o[0] + x * s[0], o[1] + y * s[1], o[2] + z * s[2]]);
    const V = P.map((p) => ({ v: add(`VERTEX_POINT('',${pt(p)})`), p }));
    const edges = new Map<string, { id: string; a: number; b: number }>();
    const edge = (a: number, b: number) => {
      const k = a < b ? `${a}-${b}` : `${b}-${a}`;
      let e = edges.get(k);
      if (!e) { const lo = Math.min(a, b), hi = Math.max(a, b); e = { id: lineEdge(V[lo]!, V[hi]!), a: lo, b: hi }; edges.set(k, e); }
      return e;
    };
    // faces as vertex loops, counter-clockwise seen from outside
    const loops = [[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [1, 2, 6, 5], [2, 3, 7, 6], [3, 0, 4, 7]];
    const faces = loops.map((l) => {
      const oes = l.map((a, i) => { const b = l[(i + 1) % 4]!; const e = edge(a, b); return add(`ORIENTED_EDGE('',*,*,${e.id},${e.a === a ? ".T." : ".F."})`); });
      const n = unit(cross(sub(P[l[1]!]!, P[l[0]!]!), sub(P[l[2]!]!, P[l[1]!]!)));
      const plane = add(`PLANE('',${ax(P[l[0]!]!, n, sub(P[l[1]!]!, P[l[0]!]!))})`);
      return face(add(`EDGE_LOOP('',(${oes.join(",")}))`), plane, true);
    });
    return add(`MANIFOLD_SOLID_BREP('',${add(`CLOSED_SHELL('',(${faces.join(",")}))`)})`);
  };

  const cylinder = (o: V3, r: number, h: number) => {
    const bp: V3 = [o[0] + r, o[1], o[2]], tp: V3 = [o[0] + r, o[1], o[2] + h];
    const vb = { v: add(`VERTEX_POINT('',${pt(bp)})`), p: bp }, vt = { v: add(`VERTEX_POINT('',${pt(tp)})`), p: tp };
    const circ = (z: number, vtx: { v: string }) => {
      const c = add(`CIRCLE('',${ax([o[0], o[1], o[2] + z], [0, 0, 1], [1, 0, 0])},${f(r)})`);
      return add(`EDGE_CURVE('',${vtx.v},${vtx.v},${c},.T.)`);
    };
    const cb = circ(0, vb), ct = circ(h, vt), seam = lineEdge(vb, vt);
    const oe = (e: string, same: boolean) => add(`ORIENTED_EDGE('',*,*,${e},${same ? ".T." : ".F."})`);
    const bottom = face(add(`EDGE_LOOP('',(${oe(cb, false)}))`), add(`PLANE('',${ax(o, [0, 0, -1], [1, 0, 0])})`), true);
    const top = face(add(`EDGE_LOOP('',(${oe(ct, true)}))`), add(`PLANE('',${ax([o[0], o[1], o[2] + h], [0, 0, 1], [1, 0, 0])})`), true);
    const side = face(add(`EDGE_LOOP('',(${oe(cb, true)},${oe(seam, true)},${oe(ct, false)},${oe(seam, false)}))`), add(`CYLINDRICAL_SURFACE('',${ax(o, [0, 0, 1], [1, 0, 0])},${f(r)})`), true);
    return add(`MANIFOLD_SOLID_BREP('',${add(`CLOSED_SHELL('',(${bottom},${top},${side}))`)})`);
  };

  // ---- parts
  const world = ax([0, 0, 0], [0, 0, 1], [1, 0, 0]);
  const partReps = parts.map((p) => {
    const prod = product(p.name);
    const solid = p.kind === "box" ? box(p.origin, p.size) : cylinder(p.origin, p.radius, p.height);
    const rep = add(`ADVANCED_BREP_SHAPE_REPRESENTATION('${p.name}',(${solid},${world}),${gctx})`);
    add(`SHAPE_DEFINITION_REPRESENTATION(${prod.pds},${rep})`);
    if (p.color) colourFor(solid, p.color);
    return { ...prod, rep };
  });

  // ---- assembly (parts are already placed in world coordinates → identity transforms)
  const asm = product(assemblyName);
  const asmRep = add(`SHAPE_REPRESENTATION('${assemblyName}',(${world}),${gctx})`);
  add(`SHAPE_DEFINITION_REPRESENTATION(${asm.pds},${asmRep})`);
  partReps.forEach((pr, i) => {
    const nauo = add(`NEXT_ASSEMBLY_USAGE_OCCURRENCE('${i + 1}','${parts[i]!.name}_${i + 1}','',${asm.pd},${pr.pd},$)`);
    const pdsN = add(`PRODUCT_DEFINITION_SHAPE('Placement','Placement of an item',${nauo})`);
    const xf = add(`ITEM_DEFINED_TRANSFORMATION('','',${world},${world})`);
    const rel = add(`(REPRESENTATION_RELATIONSHIP('','',${pr.rep},${asmRep})REPRESENTATION_RELATIONSHIP_WITH_TRANSFORMATION(${xf})SHAPE_REPRESENTATION_RELATIONSHIP())`);
    add(`CONTEXT_DEPENDENT_SHAPE_REPRESENTATION(${rel},${pdsN})`);
  });

  return [
    "ISO-10303-21;", "HEADER;",
    "FILE_DESCRIPTION(('Fylz Viewer test assembly'),'2;1');",
    `FILE_NAME('${fileName}','2024-01-01T00:00:00',('fylz'),('fylz'),'fylz step-gen','fylz','');`,
    "FILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));",
    "ENDSEC;", "DATA;", ...lines, "ENDSEC;", "END-ISO-10303-21;", "",
  ].join("\n");
}

export const FIXTURE_PARTS: PartSpec[] = [
  { kind: "box", name: "Base plate", origin: [0, 0, 0], size: [60, 40, 10], color: [0.9, 0.55, 0.1] },
  { kind: "cylinder", name: "Pin", origin: [30, 20, 10], radius: 6, height: 30, color: [0.2, 0.5, 0.85] },
];
