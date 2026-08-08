export function rewriteProxyCookie(cookie: string, request: Request): string {
  const withRootPath = /;\s*Path=/i.test(cookie)
    ? cookie.replace(/;\s*Path=[^;]*/i, '; Path=/')
    : `${cookie}; Path=/`;

  const forwardedProtocol = request.headers.get('x-forwarded-proto')
    ?.split(',', 1)[0]
    ?.trim()
    .toLowerCase();
  const isHttps = forwardedProtocol === 'https' || new URL(request.url).protocol === 'https:';

  return isHttps ? withRootPath : withRootPath.replace(/;\s*Secure(?=;|$)/i, '');
}