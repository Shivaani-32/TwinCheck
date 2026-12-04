/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        bg: {
          DEFAULT: '#0a0a0b',
          soft: '#111114',
          card: '#16161a',
          raised: '#1c1c22',
        },
        edge: {
          DEFAULT: '#27272f',
          soft: '#32323c',
        },
        accent: {
          DEFAULT: '#8b5cf6',
          soft: '#a78bfa',
          dim: '#6d28d9',
          glow: 'rgba(139, 92, 246, 0.15)',
        },
        ok: '#34d399',
        warn: '#fbbf24',
        bad: '#f87171',
        muted: '#a1a1aa',
      },
      fontFamily: {
        sans: ['Inter', 'Space Grotesk', 'system-ui', 'sans-serif'],
        display: ['Space Grotesk', 'Inter', 'system-ui', 'sans-serif'],
        mono: ['ui-monospace', 'SFMono-Regular', 'Menlo', 'monospace'],
      },
      boxShadow: {
        glow: '0 0 0 1px rgba(139,92,246,0.25), 0 8px 30px rgba(0,0,0,0.35)',
      },
    },
  },
  plugins: [],
};
