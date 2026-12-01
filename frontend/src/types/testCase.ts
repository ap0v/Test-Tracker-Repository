export interface TestCase {
  id: string
  title: string
  description: string | null
  preconditions: string | null
  expectedResults: string | null
  priority: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'
  status: 'DRAFT' | 'READY' | 'ARCHIVED'
  tags: string[]
  createdByLoginId: string | null
  createdAt: string
  updatedAt: string
}

export type CreateTestCaseRequest = Omit<TestCase, 'id' | 'createdByLoginId' | 'createdAt' | 'updatedAt'> & {
  // Folders to file the new test case in; the server rejects the whole request if any is missing
  folderIds?: string[]
}

export type UpdateTestCaseRequest = Omit<TestCase, 'id' | 'createdByLoginId' | 'createdAt' | 'updatedAt'> & {
  folderIds: string[]
}