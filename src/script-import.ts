// 텔레프롬프터 원고 가져오기: txt / pptx(발표자 노트) / pdf(메모, 없으면 쪽 글)
// 모두 폰 안에서 읽는다(인터넷으로 보내지 않음).
import { unzipSync, strFromU8 } from 'fflate'

export interface Imported { name: string; text: string; note: string }

const baseName = (f: File) => f.name.replace(/\.[^.]+$/, '')

/** 글 파일: UTF-8이 아니면 한국어 옛 인코딩(EUC-KR)으로 다시 읽는다 */
async function fromTxt(f: File): Promise<Imported> {
  const buf = new Uint8Array(await f.arrayBuffer())
  let text: string
  try { text = new TextDecoder('utf-8', { fatal: true }).decode(buf) } catch { text = new TextDecoder('euc-kr').decode(buf) }
  return { name: baseName(f), text: text.replace(/\r\n/g, '\n').trim(), note: '글 파일' }
}

// ── pptx: 슬라이드 순서대로 발표자 노트(notesSlide의 본문 자리) ──
const xml = (s: string) => new DOMParser().parseFromString(s, 'application/xml')
const NS_A = 'http://schemas.openxmlformats.org/drawingml/2006/main'
const NS_P = 'http://schemas.openxmlformats.org/presentationml/2006/main'
const NS_R = 'http://schemas.openxmlformats.org/officeDocument/2006/relationships'
const NS_REL = 'http://schemas.openxmlformats.org/package/2006/relationships'

function rels(files: Record<string, Uint8Array>, path: string): Map<string, string> {
  const dir = path.slice(0, path.lastIndexOf('/'))
  const relPath = `${dir}/_rels/${path.slice(path.lastIndexOf('/') + 1)}.rels`
  const m = new Map<string, string>()
  const raw = files[relPath]
  if (!raw) return m
  for (const r of Array.from(xml(strFromU8(raw)).getElementsByTagNameNS(NS_REL, 'Relationship'))) {
    m.set(r.getAttribute('Id') ?? '', resolve(dir, r.getAttribute('Target') ?? ''))
  }
  return m
}

function resolve(dir: string, target: string): string {
  if (target.startsWith('/')) return target.slice(1)
  const parts = dir.split('/')
  for (const seg of target.split('/')) {
    if (seg === '..') parts.pop()
    else if (seg !== '.') parts.push(seg)
  }
  return parts.join('/')
}

/** 도형 안 문단들 → 줄 */
function paragraphs(el: Element): string[] {
  return Array.from(el.getElementsByTagNameNS(NS_A, 'p'))
    .map((p) => Array.from(p.getElementsByTagNameNS(NS_A, 't')).map((t) => t.textContent ?? '').join(''))
}

/** 노트 쪽에서 본문 자리(ph type="body")만: 슬라이드 그림·쪽 번호 자리는 뺀다 */
function notesBody(doc: Document): string {
  const out: string[] = []
  for (const sp of Array.from(doc.getElementsByTagNameNS(NS_P, 'sp'))) {
    const ph = sp.getElementsByTagNameNS(NS_P, 'ph')[0]
    const type = ph?.getAttribute('type')
    if (ph && type !== 'body') continue
    out.push(...paragraphs(sp))
  }
  return out.join('\n').trim()
}

async function fromPptx(f: File): Promise<Imported> {
  const files = unzipSync(new Uint8Array(await f.arrayBuffer()))
  const pres = files['ppt/presentation.xml']
  if (!pres) throw new Error('pptx 안에 발표 정보가 없어요')
  const presRels = rels(files, 'ppt/presentation.xml')
  const ids = Array.from(xml(strFromU8(pres)).getElementsByTagNameNS(NS_P, 'sldId')).map((s) => s.getAttributeNS(NS_R, 'id') ?? '')
  const sections: string[] = []
  let withNotes = 0
  ids.forEach((rid, i) => {
    const slidePath = presRels.get(rid)
    if (!slidePath || !files[slidePath]) return
    const notesPath = [...rels(files, slidePath).values()].find((t) => t.includes('notesSlides/'))
    const notes = notesPath && files[notesPath] ? notesBody(xml(strFromU8(files[notesPath]))) : ''
    if (notes) { withNotes++; sections.push(`[슬라이드 ${i + 1}]\n${notes}`) }
  })
  if (withNotes > 0) return { name: baseName(f), text: sections.join('\n\n'), note: `발표자 노트 ${withNotes}장` }
  // 노트가 하나도 없으면 슬라이드 글이라도
  const slideText = ids.map((rid, i) => {
    const p = presRels.get(rid)
    const t = p && files[p] ? paragraphs(xml(strFromU8(files[p])).documentElement).filter(Boolean).join('\n') : ''
    return t ? `[슬라이드 ${i + 1}]\n${t}` : ''
  }).filter(Boolean)
  return { name: baseName(f), text: slideText.join('\n\n'), note: '발표자 노트가 없어 슬라이드 글을 넣었어요' }
}

// ── pdf: 쪽마다 메모(주석)가 있으면 그것, 하나도 없으면 쪽 글 ──
async function fromPdf(f: File): Promise<Imported> {
  const pdfjs = await import('pdfjs-dist')
  const worker = (await import('pdfjs-dist/build/pdf.worker.min.mjs?url')).default
  pdfjs.GlobalWorkerOptions.workerSrc = worker
  // 한글 PDF 글꼴(CID)을 읽으려면 cMap이 있어야 한다(public/pdfjs, pdfjs-dist에서 복사)
  const doc = await pdfjs.getDocument({ data: new Uint8Array(await f.arrayBuffer()), cMapUrl: '/pdfjs/cmaps/', cMapPacked: true, standardFontDataUrl: '/pdfjs/standard_fonts/' }).promise
  const notes: string[] = []
  const pages: string[] = []
  for (let i = 1; i <= doc.numPages; i++) {
    const page = await doc.getPage(i)
    const ann = (await page.getAnnotations()) as { subtype?: string; contentsObj?: { str?: string }; contents?: string }[]
    const memo = ann
      .filter((a) => ['Text', 'FreeText', 'Highlight', 'Underline', 'Popup'].includes(a.subtype ?? ''))
      .map((a) => (a.contentsObj?.str ?? a.contents ?? '').trim())
      .filter(Boolean)
    if (memo.length) notes.push(`[${i}쪽]\n${[...new Set(memo)].join('\n')}`)
    const tc = await page.getTextContent()
    let line = ''; const lines: string[] = []
    for (const it of tc.items as { str?: string; hasEOL?: boolean }[]) {
      line += it.str ?? ''
      if (it.hasEOL) { if (line.trim()) lines.push(line.trim()); line = '' }
    }
    if (line.trim()) lines.push(line.trim())
    if (lines.length) pages.push(`[${i}쪽]\n${lines.join('\n')}`)
  }
  if (notes.length) return { name: baseName(f), text: notes.join('\n\n'), note: `메모 ${notes.length}쪽` }
  return { name: baseName(f), text: pages.join('\n\n'), note: pages.length ? '메모가 없어 쪽 글을 넣었어요(노트 쪽으로 내보낸 PDF면 노트 글이 포함돼요)' : '글을 찾지 못했어요(스캔한 PDF일 수 있어요)' }
}

export async function importScript(f: File): Promise<Imported> {
  const ext = f.name.toLowerCase().split('.').pop()
  if (ext === 'pptx') return fromPptx(f)
  if (ext === 'pdf') return fromPdf(f)
  if (ext === 'txt' || ext === 'md' || f.type.startsWith('text/')) return fromTxt(f)
  if (ext === 'ppt') throw new Error('옛 ppt 형식은 못 읽어요. pptx로 저장해서 넣어 주세요')
  throw new Error('txt, pptx, pdf 파일만 넣을 수 있어요')
}
