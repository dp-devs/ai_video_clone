/** @type {import('next').NextConfig} */
const nextConfig = {
  output: "standalone",
  experimental: {
      proxyTimeout: 900_000, // 10 minutes (in ms)
  },
  async rewrites() {
    const gatewayUrl = process.env.API_GATEWAY_URL || 'http://api-gateway:8080';
    return [
      {
        source: '/api/:path*',
        destination: `${gatewayUrl}/api/:path*`,
      },
    ];
  },
};

export default nextConfig;