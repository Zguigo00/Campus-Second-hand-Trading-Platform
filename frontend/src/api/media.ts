import { http, type ApiResult } from './http'

export type StorageBucketType = 'PUBLIC_ITEMS' | 'PRIVATE_EVIDENCE'

export interface PresignUploadRequest {
  bucketType: StorageBucketType
  contentType: string
  contentLength: number
}

export interface PresignedUploadResult {
  objectKey: string
  uploadUrl: string
  publicUrl: string | null
  contentType: string
  expiresInSeconds: number
}

const ALLOWED_IMAGE_MIME = new Set(['image/jpeg', 'image/png', 'image/webp'])
const MAX_FILE_BYTES = 5 * 1024 * 1024

export function validateImageFile(file: { type: string; size: number }): void {
  const mime = (file.type || '').trim().toLowerCase()
  if (!ALLOWED_IMAGE_MIME.has(mime)) {
    throw new Error('仅支持 JPG / PNG / WebP 格式图片')
  }
  if (!file.size || file.size <= 0 || file.size > MAX_FILE_BYTES) {
    throw new Error('单张图片大小需在 1B 至 5MB 之间')
  }
}

export async function presignUploadApi(payload: PresignUploadRequest): Promise<PresignedUploadResult> {
  const { data } = await http.post<ApiResult<PresignedUploadResult>>('/api/media/presign-upload', payload)
  return data.data
}

export async function uploadFileDirectly(
  file: File,
  bucketType: StorageBucketType = 'PUBLIC_ITEMS',
  deps?: {
    presignFn?: (payload: PresignUploadRequest) => Promise<PresignedUploadResult>
    fetchFn?: typeof fetch
  }
): Promise<PresignedUploadResult> {
  validateImageFile(file)
  const presign = deps?.presignFn ?? presignUploadApi
  const doFetch = deps?.fetchFn ?? fetch

  const signed = await presign({
    bucketType,
    contentType: file.type.trim().toLowerCase(),
    contentLength: file.size
  })

  const response = await doFetch(signed.uploadUrl, {
    method: 'PUT',
    headers: {
      'Content-Type': signed.contentType
    },
    body: file
  })

  if (!response.ok) {
    throw new Error(`图片直传失败（HTTP ${response.status}）`)
  }
  return signed
}
