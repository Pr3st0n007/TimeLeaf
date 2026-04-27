import type { NextConfig } from 'next';

const nextConfig: NextConfig = {
  allowedDevOrigins: ['127.0.0.1', 'localhost'],
  reactStrictMode: true,
  transpilePackages: ['@timeleaf/shared'],
  output: 'standalone',
  distDir: process.env['NEXT_DIST_DIR'] ?? '.next',
};

export default nextConfig;
