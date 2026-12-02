import React from 'react'
import { Link } from 'react-router-dom'
import { Compass } from 'lucide-react'
import Button from '../components/ui/Button'
export default function NotFoundPage() {
  return (
    <div className="min-h-screen flex flex-col items-center justify-center gap-3 text-center px-6 bg-bg">
      <div className="w-14 h-14 rounded-full bg-accent-light flex items-center justify-center mb-2"><Compass size={26} className="text-accent" /></div>
      <h1 className="font-display font-semibold text-2xl text-ink">Page not found</h1>
      <p className="text-ink-muted max-w-sm">The page you're looking for doesn't exist or may have moved.</p>
      <Link to="/"><Button className="mt-2">Back to dashboard</Button></Link>
    </div>
  )
}
