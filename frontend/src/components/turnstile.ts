export interface TurnstileApi {
  render?: (
    container: HTMLElement,
    options: {
      sitekey: string
      action: string
      callback: (token: string) => void
      'expired-callback'?: () => void
      'error-callback'?: () => void
    }
  ) => string
  reset: (widgetId?: string) => void
  remove?: (widgetId: string) => void
}

export function isTurnstileConfigured(siteKey: string | undefined): boolean {
  return Boolean(siteKey && siteKey.trim().length > 0)
}

export function resetTurnstileWidget(api: Pick<TurnstileApi, 'reset'> | undefined, widgetId: string | null): void {
  if (api && widgetId) {
    api.reset(widgetId)
  }
}

let scriptLoadingPromise: Promise<TurnstileApi | undefined> | null = null

export function loadTurnstileScript(): Promise<TurnstileApi | undefined> {
  if (typeof window === 'undefined' || typeof document === 'undefined') {
    return Promise.resolve(undefined)
  }
  const win = window as unknown as { turnstile?: TurnstileApi }
  if (win.turnstile) {
    return Promise.resolve(win.turnstile)
  }
  if (!scriptLoadingPromise) {
    scriptLoadingPromise = new Promise((resolve, reject) => {
      const existing = document.querySelector<HTMLScriptElement>('script[data-turnstile-script]')
      if (existing) {
        existing.addEventListener('load', () => resolve(win.turnstile), { once: true })
        existing.addEventListener('error', () => reject(new Error('Failed to load Turnstile')), { once: true })
        return
      }
      const script = document.createElement('script')
      script.src = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit'
      script.async = true
      script.defer = true
      script.dataset.turnstileScript = 'true'
      script.onload = () => resolve(win.turnstile)
      script.onerror = () => reject(new Error('Failed to load Turnstile'))
      document.head.appendChild(script)
    })
  }
  return scriptLoadingPromise
}
