function double(value) {
    return value * 2;
}

const values = [2, 3, 4].map(double);
const payload = JSON.parse(JSON.stringify({ value: 6 * 7, values, text: "✓" }));
console.log(JSON.stringify(payload));
