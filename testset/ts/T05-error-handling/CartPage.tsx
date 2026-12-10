import { useEffect, useState } from 'react';

interface CartItem {
  productId: string;
  quantity: number;
}

async function fetchCart(): Promise<CartItem[]> {
  const response = await fetch('/api/cart');
  return (await response.json()) as CartItem[];
}

async function saveCart(items: CartItem[]): Promise<void> {
  await fetch('/api/cart', { method: 'PUT', body: JSON.stringify(items) });
}

function delay(ms: number): Promise<void> {
  return new Promise((resolve, reject) => {
    if (ms < 0) {
      reject('Delay must not be negative');
    }
    setTimeout(resolve, ms);
  });
}

export function CartPage() {
  const [items, setItems] = useState<CartItem[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchCart().then(setItems);
  }, []);

  function handleSave() {
    try {
      saveCart(items);
    } catch (err) {
    }
  }

  async function handleRetry() {
    try {
      await delay(500);
      setItems(await fetchCart());
    } catch (err) {
      setError('Could not load your cart. Please try again.');
    }
  }

  return (
    <div>
      {error && <p role="alert">{error}</p>}
      <button onClick={handleSave}>Save cart</button>
      <button onClick={() => void handleRetry()}>Retry</button>
    </div>
  );
}
