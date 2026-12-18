import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

// The three flows from TESTING.md, in order: the refund the employee confirms is the one the manager approves.
// Replies come from the scripted model in backend E2eApplication, which echoes the tool it called.
test.describe.configure({ mode: "serial" });

async function logIn(page: Page, username: string) {
  await page.goto("/");
  await page.getByLabel("Username").fill(username);
  await page.getByLabel("Password").fill(`${username}123`);
  await page.getByRole("button", { name: "Log in" }).click();
}

async function send(page: Page, message: string) {
  await page.getByLabel("Message").fill(message);
  await page.getByLabel("Message").press("Enter");
}

const noAxeViolations = async (page: Page) =>
  expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

test("an employee asks about an order, then a follow-up that relies on memory", async ({
  page,
}) => {
  await logIn(page, "employee");
  const log = page.getByRole("log");

  await send(page, "Where is ORD-1042?");
  await expect(log.getByText(/getOrderStatus.*IN_TRANSIT/)).toHaveCount(1);

  await send(page, "When will it arrive?"); // no order number: only session memory knows it
  await expect(log.getByText(/getOrderStatus.*IN_TRANSIT/)).toHaveCount(2);
  await noAxeViolations(page);
});

test("an employee requests a refund and confirms it", async ({ page }) => {
  await logIn(page, "employee");
  await send(page, "Refund ORD-1042, it arrived damaged");

  const card = page.getByRole("region", { name: "Refund to confirm" });
  await expect(card).toContainText("ORD-1042");
  await expect(card).toContainText("$10.00");
  await card.getByRole("button", { name: "Confirm refund request" }).click();
  await expect(page.getByRole("status")).toContainText("ORD-1042 sent for manager approval");
  await expect(card).toBeHidden();
});

test("a manager approves the refund and it leaves the queue", async ({ page }) => {
  await logIn(page, "manager");
  await page.getByRole("button", { name: "Approvals" }).click();

  // The demo seed has other pending refunds, so act inside the ORD-1042 row.
  const row = page.getByRole("row").filter({ hasText: "ORD-1042" });
  await row.getByLabel("Note for order ORD-1042").fill("Photos checked");
  await noAxeViolations(page);
  await row.getByRole("button", { name: "Approve refund" }).click();
  await expect(page.getByRole("status")).toContainText("Refund for ORD-1042 approved.");
  await expect(row).toHaveCount(0);
});
