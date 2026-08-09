import type { NextConfig } from 'next';

const nextConfig: NextConfig = {
  allowedDevOrigins: ['127.0.0.1', 'localhost'],
  reactStrictMode: true,
  transpilePackages: ['@timeleaf/shared'],
  output: 'standalone',
  distDir: process.env['NEXT_DIST_DIR'] ?? (process.env.NODE_ENV === 'development' ? '.next-dev' : '.next-build'),
  async rewrites() {
    return {
      beforeFiles: [
        {
          source: '/api/v1/:path*',
          destination: `${process.env.BACKEND_URL || 'http://localhost:3000'}/api/v1/:path*`,
        },
      ],
    };
  },
};

export default nextConfig;
