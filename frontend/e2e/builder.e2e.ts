import { expect, test, type Browser, type BrowserContext, type Locator, type Page } from '@playwright/test'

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
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
  session = await context.storageState()
  await context.close()
})

async function signedIn(browser: Browser, baseURL: string | undefined) {
  const context = await browser.newContext({ baseURL, storageState: session })
  return context.newPage()
}

/** Creates a roadmap through the page and turns edit mode on. */
async function newRoadmap(page: Page, title: string) {
  await page.goto('/roadmaps')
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

const save = (page: Page) => page.getByRole('button', { name: 'Save', exact: true }).click()

test('a roadmap is built, saved, reloaded and edited', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await newRoadmap(page, 'Built in a browser')
  await addNode(page, 'Basics')
  await addNode(page, 'A game')
  await page.getByLabel('Required goal').check()
  await page.getByLabel('Add a prerequisite').selectOption({ label: 'Basics' })
  await page.getByRole('button', { name: 'Add prerequisite' }).click()
  await page.getByRole('button', { name: 'Add checklist item' }).click()
  await page.getByLabel('Label').fill('Draw a sprite')
  await page.getByRole('button', { name: 'Add resource' }).click()
  await page.getByLabel('Resource title').fill('Guide <b>one</b>')
  await page.getByLabel('Address').fill('https://example.com/guide')
  await save(page)
  await expect(page.getByText('Saved as version 1.')).toBeVisible()

  await page.reload()
  await expect(page.getByText('Needs: Basics')).toBeVisible()
  await expect(page.getByText('Draw a sprite (10 minutes)')).toBeVisible()
  const link = page.getByRole('link', { name: 'Guide <b>one</b>' })
  await expect(link).toHaveAttribute('href', 'https://example.com/guide')
  await expect(link).toHaveAttribute('rel', 'noopener noreferrer')

  await page.getByRole('button', { name: 'Edit mode: off' }).click()
  await page.getByRole('button', { name: 'Basics', exact: true }).click()
  await page.getByLabel('Node title').fill('First steps')

  // Closing the tab now would lose the change, so the browser asks.
  const asked = page.waitForEvent('dialog')
  await page.close({ runBeforeUnload: true })
  const dialog = await asked
  expect(dialog.type()).toBe('beforeunload')
  await dialog.dismiss()

  await save(page)
  await expect(page.getByText('Saved as version 2.')).toBeVisible()
  await page.reload()
  await expect(page.getByText('Needs: First steps')).toBeVisible()
  await page.context().close()
})

/** Moves focus with Tab alone until it is on the target. */
async function tabTo(page: Page, target: Locator) {
  for (let presses = 0; presses < 100; presses++) {
    if (await target.evaluate((element) => element === document.activeElement)) return
    await page.keyboard.press('Tab')
  }
  throw new Error(`Tab never reached ${target}`)
}

async function use(page: Page, target: Locator, key = 'Enter') {
  await tabTo(page, target)
  await page.keyboard.press(key)
}

test('a roadmap is built with the keyboard alone', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await page.goto('/roadmaps')
  await tabTo(page, page.getByLabel('Title'))
  await page.keyboard.type('Keys only')
  await page.keyboard.press('Enter')
  await use(page, page.getByRole('button', { name: 'Edit mode: off' }))

  const add = page.getByRole('button', { name: 'Add node' })
  await use(page, add)
  // A new node takes the focus into its title.
  await page.keyboard.type('Basics')
  await use(page, add)
  await page.keyboard.type('Game')
  await use(page, page.getByLabel('Required goal'), 'Space')
  await tabTo(page, page.getByLabel('Add a prerequisite'))
  await page.keyboard.type('Basics')
  await use(page, page.getByRole('button', { name: 'Add prerequisite' }))
  await use(page, page.getByRole('button', { name: 'Add checklist item' }))
  await page.keyboard.type('Draw a sprite')
  await use(page, page.getByRole('button', { name: 'Save', exact: true }))
  await expect(page.getByText('Saved as version 1.')).toBeVisible()

  await page.reload()
  await expect(page.getByText('Needs: Basics')).toBeVisible()
  await expect(page.getByText('Draw a sprite (10 minutes)')).toBeVisible()
  await page.context().close()
})

test('two tabs: a later save keeps its edits, and either side can be chosen', async ({ browser, baseURL }) => {
  const first = await signedIn(browser, baseURL)
  await newRoadmap(first, 'Two tabs')
  await addNode(first, 'Shared')
  await first.getByLabel('Required goal').check()
  await save(first)
  await expect(first.getByText('Saved as version 1.')).toBeVisible()

  const second = await first.context().newPage()
  await second.goto(first.url())
  await second.getByRole('button', { name: 'Edit mode: off' }).click()

  await first.getByLabel('Node title').fill('From the first tab')
  await save(first)
  await expect(first.getByText('Saved as version 2.')).toBeVisible()

  await second.getByRole('button', { name: 'Shared', exact: true }).click()
  await second.getByLabel('Node title').fill('From the second tab')
  await save(second)
  await expect(second.getByText('It is now at version 2.')).toBeVisible()
  await expect(second.getByLabel('Node title')).toHaveValue('From the second tab')
  await second.getByRole('button', { name: 'Keep mine' }).click()
  await expect(second.getByText('Saved as version 3.')).toBeVisible()

  await first.getByLabel('Node title').fill('Late change')
  await save(first)
  await expect(first.getByText('It is now at version 3.')).toBeVisible()
  first.once('dialog', (dialog) => dialog.accept())
  await first.getByRole('button', { name: 'Load theirs' }).click()
  await expect(first.getByRole('button', { name: 'From the second tab', exact: true })).toBeVisible()
  await expect(first.getByRole('button', { name: 'Late change', exact: true })).toHaveCount(0)
  await first.context().close()
})
