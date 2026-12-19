import { describe, expect, it, vi } from 'vitest'
import { isTurnstileConfigured, resetTurnstileWidget } from '../turnstile'

describe('turnstile helper', () => {
  it('enables widget only when site key is non-blank', () => {
    expect(isTurnstileConfigured('')).toBe(false)
    expect(isTurnstileConfigured('   ')).toBe(false)
    expect(isTurnstileConfigured(undefined)).toBe(false)
    expect(isTurnstileConfigured('0x4AAAAAA_sitekey')).toBe(true)
  })

  it('resets rendered widget id when turnstile api is available', () => {
    const reset = vi.fn()
    resetTurnstileWidget({ reset }, 'widget-123')
    expect(reset).toHaveBeenCalledWith('widget-123')

    resetTurnstileWidget({ reset }, null)
    expect(reset).toHaveBeenCalledTimes(1)
  })
})
