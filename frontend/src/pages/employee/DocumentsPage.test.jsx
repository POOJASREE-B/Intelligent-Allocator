import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, fireEvent } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { ToastProvider } from '../../context/ToastContext'
import DocumentsPage from './DocumentsPage'

vi.mock('../../api/me', () => ({ meApi: {
  documents: vi.fn(), skills: vi.fn(), uploadDocument: vi.fn(), updateDocument: vi.fn(), deleteDocument: vi.fn(),
} }))
import { meApi } from '../../api/me'

const show = () => render(<MemoryRouter><ToastProvider><DocumentsPage /></ToastProvider></MemoryRouter>)
const pdf = (name, bytes = 2048) => new File([new Uint8Array(bytes)], name, { type: 'application/pdf' })

beforeEach(() => { vi.clearAllMocks(); meApi.documents.mockResolvedValue([]); meApi.skills.mockResolvedValue([]) })

describe('resume drop box', () => {
  it('uploads a dropped file and lists the skills it found', async () => {
    meApi.uploadDocument.mockImplementation(async ({ onProgress }) => {
      onProgress(0.5)
      return { kind: 'RESUME', auto_added: ['Java', 'Docker'], suggestions: [{ skill_id: 1, label: 'Java' }, { skill_id: 2, label: 'Docker' }] }
    })
    show()
    fireEvent.drop(await screen.findByTestId('dropzone'), { dataTransfer: { files: [pdf('Poojasree-CV.pdf')] } })
    expect(await screen.findByText(/2 skills found \(Java, Docker\)/i)).toBeInTheDocument()
    expect(meApi.uploadDocument).toHaveBeenCalledWith(expect.objectContaining({ sharedWithEmployers: true }))
  })
  it('uploads several files one after another and lets the server decide what each is', async () => {
    const order = []
    meApi.uploadDocument.mockImplementation(async ({ file }) => { order.push(file.name); return { kind: 'CERTIFICATE', auto_added: [], suggestions: [] } })
    show()
    await userEvent.upload(await screen.findByLabelText(/choose files/i), [pdf('resume.pdf'), pdf('AWS-certificate.pdf')])
    await waitFor(() => expect(order).toHaveLength(2))
    expect(order).toEqual(['resume.pdf', 'AWS-certificate.pdf'])
  })
  it('shows the skills found in each stored document', async () => {
    meApi.documents.mockResolvedValue([{ id: 1, title: 'CV', kind: 'RESUME', original_filename: 'cv.pdf', size_bytes: 2048, uploaded_at: '2026-01-01T10:00:00', extraction_status: 'OK',
      shared_with_employers: true, suggestions: [{ skill_id: 1, label: 'Python', occurrences: 3, already_added: true }] }])
    show()
    expect(await screen.findByText(/skills found in this document \(1\)/i)).toBeInTheDocument()
    expect(screen.getByText(/Python/)).toBeInTheDocument()
  })
  it('refuses empty and oversized files without calling the server', async () => {
    show()
    const big = pdf('big.pdf', 10); Object.defineProperty(big, 'size', { value: 16 * 1024 * 1024 })
    fireEvent.drop(await screen.findByTestId('dropzone'), { dataTransfer: { files: [pdf('empty.pdf', 0), big] } })
    expect(await screen.findByText(/empty\.pdf is empty; big\.pdf is over 15 MB/i)).toBeInTheDocument()
    expect(meApi.uploadDocument).not.toHaveBeenCalled()
  })
  it('shows the server reason on failure and lets a temporary failure be retried', async () => {
    meApi.uploadDocument.mockRejectedValueOnce({ response: { status: 503, data: { detail: 'Busy, try again' } } }).mockResolvedValueOnce({ kind: 'RESUME', auto_added: [], suggestions: [] })
    show()
    fireEvent.drop(await screen.findByTestId('dropzone'), { dataTransfer: { files: [pdf('cv.pdf')] } })
    expect(await screen.findByRole('alert')).toHaveTextContent(/busy, try again/i)
    await userEvent.click(screen.getByRole('button', { name: /try cv\.pdf again/i }))
    expect(await screen.findByText(/0 skills found/i)).toBeInTheDocument()
    expect(meApi.uploadDocument).toHaveBeenCalledTimes(2)
  })
  it('does not offer a retry for a refusal that would fail again', async () => {
    meApi.uploadDocument.mockRejectedValue({ response: { status: 415, data: { detail: 'That file type is not accepted' } } })
    show()
    fireEvent.drop(await screen.findByTestId('dropzone'), { dataTransfer: { files: [pdf('x.exe')] } })
    expect(await screen.findByRole('alert')).toHaveTextContent(/not accepted/i)
    expect(screen.queryByRole('button', { name: /again/i })).toBeNull()
  })
  it('highlights while a file is dragged over it', async () => {
    show()
    const zone = await screen.findByTestId('dropzone')
    fireEvent.dragEnter(zone); expect(zone).toHaveAttribute('data-over', 'true')
    fireEvent.dragLeave(zone); expect(zone).toHaveAttribute('data-over', 'false')
  })
  it('uploads a pasted file', async () => {
    meApi.uploadDocument.mockResolvedValue({ auto_added: [] })
    show()
    await screen.findByTestId('dropzone')
    const event = new Event('paste', { bubbles: true, cancelable: true }); event.clipboardData = { files: [pdf('shot.png')] }
    window.dispatchEvent(event)
    await waitFor(() => expect(meApi.uploadDocument).toHaveBeenCalled())
  })
})
