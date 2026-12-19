import { http, type ApiResult } from './http'
import type { PageResult } from './items'

export interface ItemComment {
  id: number
  itemId: number
  userId: number
  userNickname: string
  isSeller: boolean
  parentId: number | null
  replyToUserId: number | null
  replyToNickname: string | null
  content: string
  createdAt: string
  replies: ItemComment[]
}

export async function listItemCommentsApi(
  itemId: number,
  page = 1,
  size = 10
): Promise<PageResult<ItemComment>> {
  const { data } = await http.get<ApiResult<PageResult<ItemComment>>>(
    `/api/items/${itemId}/comments`,
    { params: { page, size } }
  )
  return data.data
}

export async function createItemCommentApi(
  itemId: number,
  payload: { parentId?: number | null; content: string }
): Promise<ItemComment> {
  const { data } = await http.post<ApiResult<ItemComment>>(`/api/items/${itemId}/comments`, {
    parentId: payload.parentId ?? null,
    content: payload.content
  })
  return data.data
}

export async function deleteItemCommentApi(commentId: number): Promise<void> {
  await http.delete(`/api/comments/${commentId}`)
}
