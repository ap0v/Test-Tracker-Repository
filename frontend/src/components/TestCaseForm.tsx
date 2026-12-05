import { useEffect, useRef, useState } from 'react'
import type { SubmitEvent } from 'react'
import { getFolders } from '../api/folder'
import { createTestCase, getTestCaseFolderIds, updateTestCase } from '../api/testCase'
import type { Folder } from '../types/folder'
import type { TestCase, UpdateTestCaseRequest } from '../types/testCase'
interface FolderOption {
  id: string
  label: string
}

// Labels each folder with its full path so subfolders with the same name can be told apart
function toFolderOptions(folders: Folder[]): FolderOption[] {
  const foldersById = new Map(folders.map(folder => [folder.id, folder]))
  const pathOf = (folder: Folder): string => {
    const parent = folder.parentId ? foldersById.get(folder.parentId) : undefined
    return parent ? `${pathOf(parent)} / ${folder.name}` : folder.name
  }

  return folders
    .map(folder => ({ id: folder.id, label: pathOf(folder) }))
    .sort((a, b) => a.label.localeCompare(b.label))
}

interface TestCaseFormProps {
  // The folder selected in the sidebar when the form opened; it starts out checked. null means none
  folderId: string | null
  // The test case to edit; leave it out to create a new one
  testCase?: TestCase
  onSaved: () => void
  onClose: () => void
}

function TestCaseForm({ folderId: initialFolderId, testCase, onSaved, onClose }: Readonly<TestCaseFormProps>) {
  const isEditing = testCase !== undefined
  const testCaseId = testCase?.id
  // When editing, every field starts from the test case's current values
  const [title, setTitle] = useState<TestCase['title']>(testCase?.title ?? '')
  const [description, setDescription] = useState<TestCase['description']>(testCase?.description ?? null)
  const [preconditions, setPreconditions] = useState<TestCase['preconditions']>(testCase?.preconditions ?? null)
  const [expectedResults, setExpectedResults] = useState<TestCase['expectedResults']>(testCase?.expectedResults ?? null)
  const [priority, setPriority] = useState<TestCase['priority']>(testCase?.priority ?? 'MEDIUM')
  const [status, setStatus] = useState<TestCase['status']>(testCase?.status ?? 'DRAFT')
  const [tags, setTags] = useState(testCase?.tags.join(', ') ?? '')
  const [error, setError] = useState<string | null>(null)
  const [isSubmitting, setIsSubmitting] = useState(false)
  // When editing, this is filled in once the test case's folders have loaded
  const [folderIds, setFolderIds] = useState<string[]>(!isEditing && initialFolderId ? [initialFolderId] : [])
  // null until the folders have loaded
  const [folders, setFolders] = useState<FolderOption[] | null>(null)
  const [foldersError, setFoldersError] = useState<string | null>(null)
  const titleInputRef = useRef<HTMLInputElement>(null)
  // The folder list is replaced on save, so saving before it is known would take the test case out of every folder
  const canSave = !isEditing || folders !== null

  // The form only appears after "Add test case" or an edit button is clicked, so move focus to it to start typing
  useEffect(() => {
    titleInputRef.current?.focus()
  }, [])

  useEffect(() => {
    let active = true
    const fetchFolders = async () => {
      try {
        const [data, savedFolderIds] = await Promise.all([
          getFolders(),
          testCaseId ? getTestCaseFolderIds(testCaseId) : Promise.resolve(null),
        ])
        if (!active) return
        // When editing, start from the folders the test case is in; otherwise keep the sidebar's folder.
        // Drop any folder that no longer exists, since it can't be shown or unchecked
        const existingIds = new Set(data.map(folder => folder.id))
        setFolderIds(current => (savedFolderIds ?? current).filter(id => existingIds.has(id)))
        setFolders(toFolderOptions(data))
      }
      catch (error) {
        if (!active) return
        setFoldersError(error instanceof Error ? error.message : 'Failed to fetch folders.')
        // Without the list nothing can be shown as checked, so don't file the test case anywhere either
        setFolderIds([])
      }
    }

    void fetchFolders()
    return () => { active = false }
  }, [testCaseId])

  function toggleFolder(id: string, checked: boolean) {
    setFolderIds(current => checked ? [...current, id] : current.filter(folderId => folderId !== id))
  }

  async function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (isSubmitting || !canSave) return

    const request: UpdateTestCaseRequest = {
      title,
      description,
      preconditions,
      expectedResults,
      priority,
      status,
      tags: tags.split(',').map(tag => tag.trim()).filter(tag => tag.length > 0),
      folderIds,
    }

    setError(null)
    setIsSubmitting(true)

    try {
      if (testCaseId) {
        await updateTestCase(testCaseId, request)
      } else {
        await createTestCase(request)
      }
    } catch (err) {
      const fallback = isEditing
        ? 'Unable to save the changes. Please try again.'
        : 'Unable to create the test case. Please try again.'
      setError(err instanceof Error ? err.message : fallback)
      return
    } finally {
      setIsSubmitting(false)
    }

    onSaved()
  }

  let folderMessage: string | null = null
  if (folders === null && !foldersError) folderMessage = 'Loading folders…'
  else if (folders?.length === 0) folderMessage = 'No folders yet.'

  let submitLabel = isEditing ? 'Save changes' : 'Create test case'
  if (isSubmitting) submitLabel = isEditing ? 'Saving…' : 'Creating test case…'
  // The page's "Add test case" button points at "new-test-case"
  const sectionId = isEditing ? 'edit-test-case' : 'new-test-case'

  return (
    <section className="test-case-form" id={sectionId} aria-labelledby={`${sectionId}-heading`}>
      <header className="section-heading">
        <h2 id={`${sectionId}-heading`}>{isEditing ? 'Edit test case' : 'New test case'}</h2>
        <p>
          {isEditing
            ? 'Update the details, status, or folders of this test case.'
            : 'Describe what to test and what a successful result looks like.'}
        </p>
      </header>
      <form onSubmit={handleSubmit} aria-busy={isSubmitting}>
        <fieldset className="form-grid" disabled={isSubmitting}>
          <legend className="visually-hidden">Test case details</legend>
          <div className="form-field form-field--full">
            <label htmlFor="test-case-title">Title <span className="muted">(required)</span></label>
            <input
              id="test-case-title"
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Sign in with valid credentials"
              required
              ref={titleInputRef}
              data-testid="title-input"
            />
          </div>
          <div className="form-field form-field--full">
            <label htmlFor="test-case-description">Description</label>
            <textarea
              id="test-case-description"
              value={description ?? ''}
              onChange={(e) => setDescription(e.target.value || null)}
              placeholder="What does this test cover?"
              rows={3}
              data-testid="description-input"
            />
          </div>
          <div className="form-field">
            <label htmlFor="test-case-preconditions">Preconditions</label>
            <textarea
              id="test-case-preconditions"
              value={preconditions ?? ''}
              onChange={(e) => setPreconditions(e.target.value || null)}
              placeholder="What needs to be in place before testing?"
              rows={3}
              data-testid="preconditions-input"
            />
          </div>
          <div className="form-field">
            <label htmlFor="test-case-expected-results">Expected results</label>
            <textarea
              id="test-case-expected-results"
              value={expectedResults ?? ''}
              onChange={(e) => setExpectedResults(e.target.value || null)}
              placeholder="What should happen when the test passes?"
              rows={3}
              data-testid="expected-results-input"
            />
          </div>
          <div className="form-field">
            <label htmlFor="test-case-priority">Priority</label>
            <select
              id="test-case-priority"
              value={priority}
              onChange={(e) => setPriority(e.target.value as TestCase['priority'])}
              data-testid="priority-select"
            >
              <option value="LOW">Low</option>
              <option value="MEDIUM">Medium</option>
              <option value="HIGH">High</option>
              <option value="CRITICAL">Critical</option>
            </select>
          </div>
          <div className="form-field">
            <label htmlFor="test-case-status">Status</label>
            <select
              id="test-case-status"
              value={status}
              onChange={(e) => setStatus(e.target.value as TestCase['status'])}
              data-testid="status-select"
            >
              <option value="DRAFT">Draft</option>
              <option value="READY">Ready</option>
              <option value="ARCHIVED">Archived</option>
            </select>
          </div>
          <div className="form-field form-field--full">
            <label htmlFor="test-case-tags">Tags</label>
            <input
              id="test-case-tags"
              type="text"
              value={tags}
              onChange={(e) => setTags(e.target.value)}
              placeholder="e.g. authentication, smoke test"
              aria-describedby="test-case-tags-hint"
              data-testid="tags-input"
            />
            <p className="field-hint" id="test-case-tags-hint">Separate tags with commas.</p>
          </div>
          <fieldset className="form-field form-field--group" aria-describedby="test-case-folders-hint">
            <legend className="form-field-label">Folders</legend>
            <div className="folder-picker" data-testid="folder-picker">
              {folderMessage && <p className="field-hint">{folderMessage}</p>}
              {foldersError && (
                <p className="field-hint">
                  {foldersError}
                  {isEditing && ' Changes can\'t be saved until the folders load, so close the form and try again.'}
                </p>
              )}
              {folders?.map(folder => (
                <label className="folder-picker-option" key={folder.id}>
                  <input
                    type="checkbox"
                    checked={folderIds.includes(folder.id)}
                    onChange={(e) => toggleFolder(folder.id, e.target.checked)}
                  />
                  {folder.label}
                </label>
              ))}
            </div>
            <p className="field-hint" id="test-case-folders-hint">Leave all unchecked to keep it out of every folder.</p>
          </fieldset>
        </fieldset>

        {error && <p className="feedback feedback--error" role="alert">{error}</p>}

        <div className="form-actions">
          <button
            className="button button--secondary"
            type="button"
            onClick={onClose}
            disabled={isSubmitting}
            data-testid="close-button"
          >
            Cancel
          </button>
          <button
            className="button button--primary"
            type="submit"
            disabled={isSubmitting || !canSave}
            data-testid="submit-button"
          >
            {submitLabel}
          </button>
        </div>
      </form>
    </section>
  )
}

export default TestCaseForm
