import test from 'node:test';
import assert from 'node:assert/strict';
import {adjustQuantity, canCheckout, cartLimit, putProduct, stockStatus} from './src/cartStock.js';

const box = {id: 'box', name: 'Box', category: 'accessories', price: 1399, stock: 2, inStock: true};
const cable = {...box, id: 'cable', price: 999};
const catalogue = (...items) => new Map(items.map(p => [p.id, p]));
const products = catalogue(box, cable);

test('cart adds up to the last unit, refusing further + and Add without writes', () => {
  let cart = [];
  for (let i = 0; i < 20; i++) cart = putProduct(cart, products, box.id).cart;
  assert.equal(cart[0].quantity, 2);
  assert.equal(stockStatus(cart, box.id, box).remaining, 0);
  assert.ok(canCheckout(cart, products));
  const more = adjustQuantity(cart, products, box.id, 1);
  assert.ok(more.error);
  assert.equal(more.cart, cart);
  assert.equal(putProduct(cart, products, box.id, 1, true).cart, cart);
});

test('multi-unit and invalid selections do not silently clamp or partially add', () => {
  const cart = [{...box, quantity: 1}];
  for (const units of [0, -1, 2, 1.5, '1', null, Infinity, NaN, Number.MAX_SAFE_INTEGER]) {
    const result = putProduct(cart, products, box.id, units);
    assert.ok(result.error);
    assert.equal(result.cart, cart);
  }
  assert.ok(putProduct([], products, box.id, 3, true).error);
  assert.equal(putProduct([], products, box.id, 2, true).cart[0].quantity, 2);
});

test('stock drop blocks checkout, but quantity can still be reduced or removed', () => {
  const cart = [{...box, quantity: 4, stock: 10, selectedColor: 'Blue'}, {...cable, quantity: 1}];
  assert.ok(!canCheckout(cart, products));
  assert.ok(putProduct(cart, products, cable.id, 1, true).error);
  const reduced = adjustQuantity(cart, products, box.id, -1).cart;
  assert.equal(reduced[0].quantity, 3);
  assert.equal(cart[0].quantity, 4);
  assert.ok(!canCheckout(reduced, products));
  const ready = adjustQuantity(reduced, products, box.id, -1).cart;
  assert.ok(canCheckout(ready, products));
  assert.equal(ready[0].selectedColor, 'Blue');
  assert.equal(ready[1], cart[1]);
  assert.equal(stockStatus(ready, box.id, {...box, stock: 4}).remaining, 2);
});

test('missing, sold-out, disabled and invalid inventory block all increases', () => {
  const cart = [{...box, quantity: 1}];
  for (const patch of [null, {stock: 0}, {stock: -1}, {stock: 1.2}, {stock: '2'}, {stock: undefined},
      {inStock: false}, {active: false}, {isActive: false}, {category: 'smartphones'}, {price: 0}]) {
    const live = patch ? catalogue({...box, ...patch}) : catalogue();
    assert.ok(!canCheckout(cart, live));
    assert.ok(adjustQuantity(cart, live, box.id, 1).error);
    assert.ok(putProduct([], live, box.id).error);
    assert.ok(putProduct(cart, live, box.id, 1, true).error);
    assert.deepEqual(adjustQuantity(cart, live, box.id, -1).cart, []);
  }
});

test('restored rows share one inventory limit, even for different colours', () => {
  const cart = [{...box, quantity: 1, selectedColor: 'Blue'}, {...box, quantity: 1, selectedColor: 'White'}];
  assert.equal(stockStatus(cart, box.id, box).remaining, 0);
  assert.ok(adjustQuantity(cart, products, box.id, 1).error);
  assert.deepEqual(adjustQuantity(cart, products, box.id, -1).cart, [cart[1]]);
  assert.ok(!canCheckout(cart, catalogue({...box, stock: 1})));
});

test('the 99-unit order limit applies when more stock is available', () => {
  const bulk = {...box, stock: 150};
  const live = catalogue(bulk);
  assert.equal(cartLimit(bulk), 99);
  const cart = putProduct([], live, box.id, 99).cart;
  assert.ok(canCheckout(cart, live));
  assert.ok(adjustQuantity(cart, live, box.id, 1).error);
  assert.ok(!canCheckout([{...box, quantity: 100}], live));
  assert.ok(!canCheckout([{...box, quantity: 0}], live));
  assert.ok(!canCheckout([], live));
});

test('Buy still preserves 2398 across products, and explicit Add still increments', () => {
  const first = putProduct([], products, box.id).cart;
  const both = putProduct(first, products, cable.id, 1, true).cart;
  const again = putProduct(both, products, box.id, 1, true);
  assert.equal(again.cart, both);
  assert.equal(again.cart.reduce((n, p) => n + p.price * p.quantity, 0), 2398);
  assert.equal(putProduct(both, products, box.id).cart[0].quantity, 2);
});
