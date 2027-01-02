/** The server allows 500 KB and 2000 pixels. */
const MAX_BYTES = 500 * 1024
const MAX_SIDE = 1280
/** From good to still readable. */
const QUALITIES = [0.8, 0.6, 0.4]

/**
 * A photo of a phone has 3 to 10 MB. We draw it again with fewer pixels, so it is also fast on a slow network.
 * The new file has only the pixels. The place where the photo was taken is not in it any more.
 */
export async function makeSmaller(photo: Blob): Promise<Blob> {
  const original = await createImageBitmap(photo).catch(() => {
    throw new Error('This file is not a photo.')
  })
  const scale = Math.min(1, MAX_SIDE / Math.max(original.width, original.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(original.width * scale)
  canvas.height = Math.round(original.height * scale)
  canvas.getContext('2d')?.drawImage(original, 0, 0, canvas.width, canvas.height)
  original.close()

  for (const quality of QUALITIES) {
    const smaller = await toPicture(canvas, 'image/jpeg', quality)
    if (smaller.size <= MAX_BYTES) {
      return smaller
    }
  }
  throw new Error('This photo is too big.')
}

export function toPicture(canvas: HTMLCanvasElement, type: string, quality?: number): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('This picture cannot be saved.'))), type, quality)
  })
}
