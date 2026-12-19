import { describe, expect, it, vi } from 'vitest'
import { validateImageFile, uploadFileDirectly } from '../media'

describe('media R2 direct upload helpers', () => {
  it('rejects disallowed MIME types and oversized or empty files', () => {
    expect(() => validateImageFile({ type: 'image/svg+xml', size: 1024 })).toThrow()
    expect(() => validateImageFile({ type: 'text/html', size: 1024 })).toThrow()
    expect(() => validateImageFile({ type: 'image/png', size: 0 })).toThrow()
    expect(() => validateImageFile({ type: 'image/jpeg', size: 5 * 1024 * 1024 + 1 })).toThrow()

    expect(() => validateImageFile({ type: 'image/jpeg', size: 2048 })).not.toThrow()
    expect(() => validateImageFile({ type: 'image/png', size: 2048 })).not.toThrow()
    expect(() => validateImageFile({ type: 'image/webp', size: 2048 })).not.toThrow()
  })

  it('requests presigned URL then PUTs directly without leaking Authorization header', async () => {
    const presignMock = vi.fn().mockResolvedValue({
      objectKey: 'items/10/202612/abc.png',
      uploadUrl: 'https://r2.example.com/signed-put',
      publicUrl: 'https://img.example.com/items/10/202612/abc.png',
      contentType: 'image/png',
      expiresInSeconds: 300
    })

    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 })
    const fakeFile = new Blob(['png-bytes'], { type: 'image/png' }) as unknown as File

    const res = await uploadFileDirectly(fakeFile, 'PUBLIC_ITEMS', {
      presignFn: presignMock,
      fetchFn: fetchMock as unknown as typeof fetch
    })

    expect(presignMock).toHaveBeenCalledWith({
      bucketType: 'PUBLIC_ITEMS',
      contentType: 'image/png',
      contentLength: fakeFile.size
    })
    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('https://r2.example.com/signed-put')
    expect(init.method).toBe('PUT')
    expect(init.headers['Content-Type']).toBe('image/png')
    expect(init.headers['Authorization']).toBeUndefined()
    expect(res.objectKey).toBe('items/10/202612/abc.png')
  })
})
