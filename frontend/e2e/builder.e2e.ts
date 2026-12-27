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

/** The step's box in the skill tree. */
const step = (page: Page, title: string) =>
  page.locator('g.tree-node').filter({ has: page.locator('title', { hasText: title }) })

const drawer = (page: Page) => page.getByRole('complementary')
const used = (page: Page) => page.getByText(/of \d+ minutes used/)

/** The quest the next tests work on, begun by the first of them. */
let quest = ''

test('after signing up, a roadmap is built, started and a daily session finished', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await newRoadmap(page, 'Daily session')
  await addNode(page, 'First lesson')
  await page.getByRole('button', { name: 'Add checklist item' }).click()
  await page.getByLabel('Label').fill('Read it')
  await addNode(page, 'Final project')
  await page.getByLabel('Required goal').check()
  await page.getByLabel('Add a prerequisite').selectOption({ label: 'First lesson' })
  await page.getByRole('button', { name: 'Add prerequisite' }).click()
  await save(page)
  await expect(page.getByText('Saved as version 1.')).toBeVisible()

  await page.goto('/roadmaps')
  await page.getByRole('link', { name: 'Start Daily session' }).click()
  await page.getByRole('button', { name: 'Start this quest' }).click()
  await expect(page.getByRole('heading', { name: 'Daily session', exact: true })).toBeVisible()
  quest = new URL(page.url()).pathname

  await page.getByRole('link', { name: 'Daily quest' }).click()
  await expect(used(page)).toHaveText(/^0 of 60 minutes used/)
  await page.getByRole('list', { name: "Today's sessions" }).getByRole('link', { name: 'First lesson' }).click()

  await step(page, 'First lesson').click()
  await drawer(page).getByRole('button', { name: 'Start', exact: true }).click()
  // The box shows the tick a moment after the click, which check() does not wait for.
  const item = drawer(page).getByRole('checkbox', { name: /Read it/ })
  await item.click()
  await expect(item).toBeChecked()
  await drawer(page).getByRole('button', { name: 'Complete' }).click()
  await expect(step(page, 'First lesson')).toHaveAccessibleName(/Completed/)
  await expect(step(page, 'Final project')).toHaveAccessibleName(/Available/)

  await page.getByRole('link', { name: 'Daily quest' }).click()
  await expect(used(page)).toHaveText(/^[1-9]\d* of 60 minutes used/)
  await expect(page.getByRole('list', { name: "Today's sessions" })).toContainText('Final project')
  // And after a reload, which shows what the server holds.
  await page.reload()
  await expect(used(page)).toHaveText(/^[1-9]\d* of 60 minutes used/)
  await page.context().close()
})

test('on a narrow screen the steps are listed, and nothing runs off the side', async ({ browser, baseURL }) => {
  const context = await browser.newContext({ baseURL, storageState: session, viewport: { width: 375, height: 800 } })
  const page = await context.newPage()
  await page.goto(quest)
  const steps = page.getByRole('list', { name: 'Steps' })
  await expect(steps).toBeVisible()
  await expect(page.locator('g.tree-node')).toHaveCount(0)
  await steps.getByRole('button', { name: 'Final project' }).click()
  await expect(drawer(page).getByRole('button', { name: 'Start', exact: true })).toBeVisible()

  for (const path of [quest, '/daily', '/']) {
    await page.goto(path)
    await expect(page.getByRole('heading', { level: 2 })).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0)
  }
  await context.close()
})

test('a quest is finished with the keyboard alone', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await page.goto(quest)
  // The tree is one tab stop, which starts at the first step.
  await tabTo(page, step(page, 'First lesson'))
  await page.keyboard.press('ArrowRight')
  await expect(step(page, 'Final project')).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(drawer(page).getByRole('heading', { name: 'Final project' })).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(step(page, 'Final project')).toBeFocused()

  await page.keyboard.press('Enter')
  await use(page, drawer(page).getByRole('button', { name: 'Start', exact: true }))
  // Once started, the Start button is gone and the focus is put back on the step's name.
  await expect(drawer(page).getByRole('button', { name: 'Complete' })).toBeEnabled()
  await expect(drawer(page).getByRole('heading', { name: 'Final project' })).toBeFocused()
  await use(page, drawer(page).getByRole('button', { name: 'Complete' }))
  await expect(page.getByText('You have reached every required goal of this quest.')).toBeVisible()
  await page.context().close()
})

test('an invalid manual graph is refused, fixed, saved and played', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await newRoadmap(page, 'Refused then played')
  await addNode(page, 'Warm up')
  await addNode(page, 'Show it')
  // Each needs the other, and no step is a goal.
  await page.getByLabel('Add a prerequisite').selectOption({ label: 'Warm up' })
  await page.getByRole('button', { name: 'Add prerequisite' }).click()
  await page.getByRole('button', { name: 'Warm up', exact: true }).click()
  await page.getByLabel('Add a prerequisite').selectOption({ label: 'Show it' })
  await page.getByRole('button', { name: 'Add prerequisite' }).click()
  await save(page)

  await expect(page.getByRole('alert')).toContainText('Not saved.')
  const refused = page.getByRole('region', { name: /Refused by the server/ })
  await expect(refused).toContainText('depend on each other in a cycle')
  await expect(refused).toContainText('required goal')
  await expect(page.getByText(/^Saved as version/)).toHaveCount(0)

  await page.getByRole('button', { name: 'Remove prerequisite Show it' }).click()
  await page.getByRole('button', { name: 'Show it', exact: true }).click()
  await page.getByLabel('Required goal').check()
  await save(page)
  // The first version: nothing of the refused save was kept.
  await expect(page.getByText('Saved as version 1.')).toBeVisible()
  await expect(refused).toHaveCount(0)

  await page.goto('/roadmaps')
  await page.getByRole('link', { name: 'Start Refused then played' }).click()
  await page.getByRole('button', { name: 'Start this quest' }).click()
  await expect(page.getByRole('heading', { name: 'Refused then played', exact: true })).toBeVisible()
  for (const title of ['Warm up', 'Show it']) {
    await step(page, title).click()
    await drawer(page).getByRole('button', { name: 'Start', exact: true }).click()
    await drawer(page).getByRole('button', { name: 'Complete' }).click()
    await expect(step(page, title)).toHaveAccessibleName(/Completed/)
  }
  await expect(page.getByText('You have reached every required goal of this quest.')).toBeVisible()
  await page.context().close()
})

test('a curated roadmap is started and a daily session finished', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  const listed = await page.request.get('/api/catalog')
  expect(listed.ok(), `the catalog answered ${listed.status()}`).toBe(true)
  const { entries } = (await listed.json()) as { entries: { title: string }[] }
  // Curated templates need a person's approval. Until there is one, this part of task 1.12.1 is not covered.
  test.skip(entries.length === 0, 'no approved template')
  const { title } = entries[0]!

  await page.goto('/catalog')
  await page.getByRole('link', { name: `Start ${title}`, exact: true }).click()
  // The tests before this one have used up today's minutes.
  const token = (await page.context().cookies()).find((cookie) => cookie.name === 'XSRF-TOKEN')!.value
  const raised = await page.request.patch('/api/me', {
    headers: { 'X-XSRF-TOKEN': token },
    data: { dailyBudgetMinutes: 1440 },
  })
  expect(raised.ok(), `/api/me answered ${raised.status()}`).toBe(true)
  await page.reload()
  await page.getByRole('button', { name: 'Start this quest' }).click()
  await expect(page.getByRole('heading', { name: title, exact: true })).toBeVisible()

  await page.getByRole('link', { name: 'Daily quest' }).click()
  const session = page
    .getByRole('list', { name: "Today's sessions" })
    .getByRole('listitem')
    .filter({ hasText: `from ${title},` })
    .first()
  const link = session.getByRole('link')
  const lesson = (await link.textContent())!
  const before = await used(page).textContent()
  await link.click()
  await step(page, lesson).first().click()
  await drawer(page).getByRole('button', { name: 'Start', exact: true }).click()
  await drawer(page).getByRole('button', { name: 'Complete' }).click()
  await expect(step(page, lesson).first()).toHaveAccessibleName(/Completed/)

  await page.getByRole('link', { name: 'Daily quest' }).click()
  await expect(used(page)).not.toHaveText(before!)
  await page.reload()
  await expect(used(page)).not.toHaveText(before!)
  await page.context().close()
})

test('Back with unsaved changes in the editor asks first', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  await page.goto('/roadmaps')
  await page.getByRole('link', { name: 'Daily session', exact: true }).click()
  await page.getByRole('button', { name: 'Edit mode: off' }).click()
  await page.getByRole('button', { name: 'First lesson', exact: true }).click()
  await page.getByLabel('Node title').fill('Not saved yet')
  const editor = page.url()

  /** Presses Back and answers the browser's question. */
  async function back(leave: boolean) {
    const asked = page.waitForEvent('dialog')
    await page.evaluate(() => window.history.back())
    const dialog = await asked
    expect(dialog.type()).toBe('beforeunload')
    await (leave ? dialog.accept() : dialog.dismiss())
  }

  await back(false)
  expect(page.url()).toBe(editor)
  await expect(page.getByLabel('Node title')).toHaveValue('Not saved yet')

  await back(true)
  await expect(page.getByRole('heading', { name: 'My roadmaps' })).toBeVisible()
  await page.context().close()
})

/** Four layers of 50 steps, the last layer the goals, each step linked to the next layer, up to `links` links. */
function largeGraph(links: number) {
  const nodes = Array.from({ length: 200 }, (_, i) => ({
    key: `new:n${i}`,
    title: `Node ${i}`,
    tier: Math.floor(i / 50) + 1,
    estimatedMinutes: 10 + (i % 50),
    requiredGoal: i >= 150,
    checklist: [],
    resources: [],
  }))
  const edges: { from: string; to: string }[] = []
  for (let shift = 0; edges.length < links; shift++) {
    for (let from = 0; from < 150 && edges.length < links; from++) {
      const to = (Math.floor(from / 50) + 1) * 50 + ((from + shift) % 50)
      edges.push({ from: `new:n${from}`, to: `new:n${to}` })
    }
  }
  return { baseVersionId: null, nodes, edges }
}

/** Saves a large roadmap, starts it and answers the quest's page. */
async function largeQuest(page: Page, links: number) {
  const token = (await page.context().cookies()).find((cookie) => cookie.name === 'XSRF-TOKEN')!.value
  const headers = { 'X-XSRF-TOKEN': token }
  const sent = async (method: 'post' | 'put', path: string, data: unknown) => {
    const answer = await page.request[method](path, { headers, data })
    expect(answer.ok(), `${path} answered ${answer.status()}`).toBe(true)
    return answer.json()
  }
  const roadmap = await sent('post', '/api/roadmaps', { title: `Large ${links}` })
  const draft = await sent('put', `/api/roadmaps/${roadmap.id}/draft`, largeGraph(links))
  const enrollment = await sent('post', `/api/roadmaps/${roadmap.id}/enroll`, {
    versionId: draft.version.id,
    startingLevel: 'BEGINNER',
    confirmedNodeKeys: [],
  })
  return `/enrollments/${enrollment.id}`
}

/** Loads a page `loads` times and answers the milliseconds until `shown` was painted, fastest first. */
async function loadTimes(page: Page, path: string, shown: { selector: string; count: number; text?: string }) {
  // Notes the time since the page was asked for at which it was all there.
  await page.addInitScript(({ selector, count, text }) => {
    const seen = new MutationObserver(() => {
      const found = [...document.querySelectorAll(selector)].filter((each) => !text || each.textContent!.includes(text))
      if (found.length < count) return
      seen.disconnect()
      requestAnimationFrame(() => setTimeout(() => Object.assign(window, { drawn: performance.now() })))
    })
    seen.observe(document, { childList: true, subtree: true, characterData: true })
  }, shown)
  const times: number[] = []
  for (let load = 0; load < 5; load++) {
    await page.goto(path)
    const drawn = await page.waitForFunction(() => (window as unknown as { drawn?: number }).drawn)
    times.push(Math.round((await drawn.jsonValue())!))
  }
  return times.sort((a, b) => a - b)
}

// The requirement is under 1 second on a mid-range laptop (§13). The unthrottled times are printed to be read against
// that; the bound asserted on them is loose, so that a slow shared build machine does not fail the run. With the
// processor slowed 4 times the requirement itself is asserted. That is a proxy for a mid-range laptop, not a
// measurement on one, and it may not slow the worker that lays the tree out.
for (const slowdown of [1, 4]) {
  for (const links of [297, 1000]) {
    const throttled = slowdown > 1 ? `, processor slowed ${slowdown} times (proxy)` : ''
    test(`the skill tree of 200 steps and ${links} links is drawn${throttled}`, async ({ browser, baseURL }) => {
      const page = await signedIn(browser, baseURL)
      await page.goto('/')
      const path = await largeQuest(page, links)
      const processor = await page.context().newCDPSession(page)
      await processor.send('Emulation.setCPUThrottlingRate', { rate: slowdown })
      const times = await loadTimes(page, path, { selector: 'g.tree-node', count: 200 })
      console.log(`200 steps, ${links} links${throttled}: drawn after ${times.join(', ')} ms, median ${times[2]} ms.`)
      expect(times[2]).toBeLessThan(slowdown > 1 ? 1000 : 5000)
      await page.context().close()
    })
  }
}

// The requirement is a median under 500 ms (§13). The account by now has several quests, two of them of 200 steps.
test('the daily view loads in under 500 ms at the median', async ({ browser, baseURL }) => {
  const page = await signedIn(browser, baseURL)
  const times = await loadTimes(page, '/daily', { selector: 'p', count: 1, text: 'minutes used' })
  console.log(`/daily: shown after ${times.join(', ')} ms, median ${times[2]} ms.`)
  expect(times[2]).toBeLessThan(500)
  await page.context().close()
})
