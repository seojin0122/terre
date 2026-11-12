// 오른쪽 카드를 접었는지. 카드를 다시 펴는 순간에 사업장으로 날아가는 지도 맞춤(pad)이 같은 차례에 일어나므로,
// 화면(class)이 바뀌기를 기다리지 않고 바로 알린다.

let folded = false;

export const isPanelFolded = () => folded;
export const setPanelFolded = (value: boolean) => { folded = value; };
