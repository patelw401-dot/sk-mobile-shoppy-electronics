import test from 'node:test';
import assert from 'node:assert/strict';
import {validSpecifications,approvedRating,galleryPhotos} from './productParity.js';
test('copied Android charger template is hidden',()=>{assert.deepEqual(validSpecifications({'Port Type':'Dual','Input':'240V','Output':'65W','Compatibility':'Phone','Charging Power':'65W Max Power Delivery (GaN III)','Other':'x'}),[]);});
test('real specs retained; copied phrases and blanks removed',()=>{assert.deepEqual(validSpecifications({Capacity:'10000 mAh',Empty:' ',CPU:'High-efficiency multi-core chipset'}),[['Capacity','10000 mAh']]);});
test('only valid approved reviews count',()=>{assert.deepEqual(approvedRating([{rating:5,isApproved:true},{rating:3,isApproved:true},{rating:1,isApproved:false},{rating:10,isApproved:true}]),{count:2,average:4});assert.deepEqual(approvedRating([]),{count:0,average:null});});
test('photos follow Android ordering and deduplicate',()=>{assert.deepEqual(galleryPhotos({images:[' a ','b','a',''],primaryImage:'c'}),['a','b','c']);});
