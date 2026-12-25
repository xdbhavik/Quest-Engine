import { expect, test, type BrowserContext, type Page } from '@playwright/test'

// check-builder.sh chooses the account, so that it can remove it afterwards.
const username = process.env.E2E_USERNAME
const password = process.env.E2E_PASSWORD

test.describe.configure({ mode: 'serial' })

/** The signed-in session, kept so that the sign-in rate limit is not used up. */
let session: Awaited<ReturnType<BrowserContext['storageState']>>

test.beforeAll(async ({ browser, baseURL }) => {
  if (!username || !password) throw new Error('Run these tests with scripts/ci/check-builder.sh.')
  const context = await browser.newContext({ baseURL })
  const page = await context.newPage()
  await page.goto('/')
  await page.getByRole('button', { name: 'I need an account' }).click()
  await page.getByLabel('Email').fill(`${username}@example.invalid`)
  await page.getByLabel(/^Username/).fill(username)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Register and sign in' }).click()
  await expect(page.getByRole('heading', { name: 'My roadmaps' })).toBeVisible()
  session = await context.storageState()
  await context.close()
})

async function signedIn(browser: import('@playwright/test').Browser, baseURL: string | undefined) {
  const context = await browser.newContext({ baseURL, storageState: session })
  return context.newPage()
}

/** Creates a roadmap through the page and turns edit mode on. */
async function newRoadmap(page: Page, title: string) {
  await page.goto('/')
  await page.getByLabel('Title').fill(title)
  await page.getByRole('button', { name: 'Create' }).click()
  await page.getByRole('button', { name: 'Edit mode: off' }).click()
}

async function addNode(page: Page, title: string) {
  await page.getByRole('button', { name: 'Add node' }).click()
  await page.getByLabel('Node title').fill(title)
}

const node = (page: Page, title: string) => page.locator('svg g[data-key]').filter({ hasText: title })

test('a link is drawn by dragging, and removed by selecting it', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await newRoadmap(page, 'Pointer')
  await addNode(page, 'Basics')
  await addNode(page, 'A game')

  await node(page, 'Basics').locator('.handle').dragTo(node(page, 'A game'))
  await expect(page.getByText('Needs: Basics')).toBeVisible()

  // The line is flat, so it has no box to click: aim between the two nodes.
  await page.locator('.canvas').scrollIntoViewIfNeeded()
  const from = (await node(page, 'Basics').locator('rect').boundingBox())!
  const to = (await node(page, 'A game').locator('rect').boundingBox())!
  await page.mouse.click((from.x + from.width + to.x) / 2, from.y + from.height / 2)
  await expect(page.getByText('Selected: A game needs Basics.')).toBeVisible()
  await page.getByRole('button', { name: 'Remove link' }).click()
  await expect(page.getByText('Needs: Basics')).toHaveCount(0)
  await page.context().close()
})
