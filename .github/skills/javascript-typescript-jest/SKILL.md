---
name: javascript-typescript-jest
description: "Best practices for writing JavaScript/TypeScript unit and integration tests using Jest and React Testing Library. Covers test structure, mocking strategies, async testing, and accessibility-first component tests. Triggers on: write jest test, unit test with jest, mock module jest, test react component, react testing library, jest typescript."
argument-hint: "[describe the function, module, or component to test]"
---

# JavaScript/TypeScript Jest Testing Best Practices

Write tests for:

```
${selection}
```

---

## Test Structure

### Standard Structure (AAA Pattern)

```typescript
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { EventCard } from './EventCard';

describe('EventCard', () => {
  const defaultProps = {
    id: '1',
    title: 'Team Meeting',
    startAt: new Date('2026-05-15T10:00:00Z'),
    endAt:   new Date('2026-05-15T11:00:00Z'),
    onDelete: jest.fn(),
  };

  beforeEach(() => {
    jest.clearAllMocks();  // or jest.resetAllMocks() for full reset
  });

  afterEach(() => {
    jest.resetAllMocks();
  });

  it('renders the event title', () => {
    // Arrange
    render(<EventCard {...defaultProps} />);

    // Act — (none needed for render test)

    // Assert
    expect(screen.getByRole('heading', { name: 'Team Meeting' })).toBeInTheDocument();
  });

  it('calls onDelete when delete button is clicked', async () => {
    // Arrange
    const user = userEvent.setup();
    render(<EventCard {...defaultProps} />);

    // Act
    await user.click(screen.getByRole('button', { name: /delete/i }));

    // Assert
    expect(defaultProps.onDelete).toHaveBeenCalledWith('1');
    expect(defaultProps.onDelete).toHaveBeenCalledTimes(1);
  });
});
```

---

## Mocking

### Module Mocking

```typescript
// Mock an entire module
jest.mock('@/lib/database', () => ({
  db: {
    user: {
      findUnique: jest.fn(),
      create:     jest.fn(),
    },
  },
}));

import { db } from '@/lib/database';

it('returns user by id', async () => {
  (db.user.findUnique as jest.Mock).mockResolvedValue({
    id: '1',
    email: 'test@example.com',
    name: 'Alice',
  });

  const user = await getUserById('1');
  expect(user.email).toBe('test@example.com');
  expect(db.user.findUnique).toHaveBeenCalledWith({ where: { id: '1' } });
});
```

### Spying on Functions (Without Replacing Module)

```typescript
import * as emailModule from '@/lib/email';

it('sends welcome email on registration', async () => {
  const sendSpy = jest.spyOn(emailModule, 'sendEmail').mockResolvedValue(undefined);

  await registerUser({ email: 'new@example.com', password: 'pass123' });

  expect(sendSpy).toHaveBeenCalledWith(
    expect.objectContaining({ to: 'new@example.com', subject: 'Welcome!' })
  );
});
```

### Mocking Date / Time

```typescript
beforeEach(() => {
  jest.useFakeTimers();
  jest.setSystemTime(new Date('2026-05-15T10:00:00Z'));
});

afterEach(() => {
  jest.useRealTimers();
});

it('formats date relative to now', () => {
  expect(formatRelativeTime(new Date('2026-05-15T09:00:00Z'))).toBe('1 hour ago');
});
```

---

## Async Testing

```typescript
// Resolves (success case)
it('fetches events successfully', async () => {
  const events = await getEvents({ userId: '1' });
  await expect(events).resolves.toHaveLength(3);
});

// Rejects (error case)
it('throws on unauthorized access', async () => {
  await expect(getEvents({ userId: 'other' }))
    .rejects
    .toThrow('Unauthorized');
});

// With mock resolved/rejected values
(fetchEventsMock as jest.Mock)
  .mockResolvedValueOnce([]) // first call returns empty
  .mockRejectedValueOnce(new Error('Network error')); // second call throws
```

---

## React Testing Library — Component Tests

### Core Principles

- **Accessibility-first queries:** `getByRole` → `getByLabel` → `getByText` → `getByTestId`
- **Use `userEvent`** (not `fireEvent`) — simulates real browser events including focus, keyboard navigation
- **Never query by class or test ID as default** — use semantically meaningful queries
- **Test behavior, not implementation** — test what the user sees, not internal state

```typescript
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

it('submits the create event form', async () => {
  const user = userEvent.setup();
  const onSubmitMock = jest.fn();
  render(<CreateEventForm onSubmit={onSubmitMock} />);

  // Fill form
  await user.type(screen.getByLabelText('Event Title'), 'Standup');
  await user.type(screen.getByLabelText('Start Date'), '2026-05-20');
  await user.selectOptions(screen.getByRole('combobox', { name: 'Duration' }), '30min');

  // Submit
  await user.click(screen.getByRole('button', { name: 'Create Event' }));

  // Assert
  await waitFor(() => {
    expect(onSubmitMock).toHaveBeenCalledWith({
      title: 'Standup',
      startDate: '2026-05-20',
      duration: '30min',
    });
  });
});
```

### Async Component Loading (Suspense / Server Components simulation)

```typescript
it('shows loading state then data', async () => {
  render(<EventList userId="1" />);

  // Loading state
  expect(screen.getByRole('progressbar')).toBeInTheDocument();

  // Data loaded
  await screen.findByRole('list');
  expect(screen.getAllByRole('listitem')).toHaveLength(3);
});
```

---

## Common Matchers Reference

| Assertion | Use For |
|-----------|---------|
| `toBeInTheDocument()` | Element exists in DOM |
| `toBeVisible()` | Element is visible (not `display:none`) |
| `toBeDisabled()` | Form element is disabled |
| `toHaveValue('text')` | Input has specific value |
| `toHaveTextContent('text')` | Element contains text |
| `toHaveFocus()` | Element has keyboard focus |
| `toHaveClass('active')` | Element has CSS class |
| `toHaveBeenCalledWith(args)` | Mock called with specific args |
| `toHaveBeenCalledTimes(n)` | Mock called N times |
| `toMatchInlineSnapshot(...)` | Inline snapshot comparison |
| `toThrow('message')` | Function throws error |

---

## File Structure

```
src/
  components/
    EventCard/
      EventCard.tsx
      EventCard.test.tsx          # Unit test
      EventCard.stories.tsx       # Storybook (optional)
  lib/
    events/
      events.service.ts
      events.service.test.ts      # Unit test
      events.service.integration.test.ts  # Integration test
```

## Jest Configuration (jest.config.ts)

```typescript
import type { Config } from 'jest';
import nextJest from 'next/jest.js';

const createJestConfig = nextJest({ dir: './' });

const config: Config = {
  testEnvironment: 'jsdom',
  setupFilesAfterFramework: ['<rootDir>/jest.setup.ts'],
  moduleNameMapper: {
    '^@/(.*)$': '<rootDir>/src/$1',
  },
  coverageThreshold: {
    global: { branches: 80, functions: 80, lines: 80, statements: 80 },
  },
};

export default createJestConfig(config);
```
